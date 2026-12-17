use crate::models::{
    extract_extension, guess_mime, now_ms, BatchOpResult, FileDetails, GpuTelemetry, OpFailure,
    SafeBoxItem, SafeBoxStatus, TaggedItem, TrashItem, ZipEntryInfo,
};
use crate::scanner::{self, build_file_entry};
use rayon::prelude::*;
use sha2::{Digest, Sha256};
use std::fs::{self, File};
use std::io::{self, Read, Write};
use std::path::{Component, Path, PathBuf};
use zip::write::SimpleFileOptions;
use zip::{CompressionMethod, ZipArchive, ZipWriter};

const COPY_BUF_SIZE: usize = 128 * 1024; // 128 KiB streaming buffer

pub fn compute_sha256_file(path: &Path) -> Result<String, String> {
    let mut file = File::open(path).map_err(|e| format!("Open error: {}", e))?;
    let mut hasher = Sha256::new();
    let mut buf = [0u8; 65536];
    loop {
        let n = file.read(&mut buf).map_err(|e| format!("Read error: {}", e))?;
        if n == 0 {
            break;
        }
        hasher.update(&buf[..n]);
    }
    let digest = hasher.finalize();
    Ok(digest.iter().map(|b| format!("{:02x}", b)).collect())
}

/// Generates a non-colliding destination path like `file (1).txt` if `dest` already exists.
fn resolve_unique_dest(dest_dir: &Path, name: &str) -> PathBuf {
    let candidate = dest_dir.join(name);
    if !candidate.exists() {
        return candidate;
    }
    let p = Path::new(name);
    let stem = p
        .file_stem()
        .and_then(|s| s.to_str())
        .unwrap_or(name);
    let ext = p.extension().and_then(|e| e.to_str());
    for i in 1..10_000 {
        let next_name = match ext {
            Some(e) if !p.is_dir() => format!("{} ({}).{}", stem, i, e),
            _ => format!("{} ({})", name, i),
        };
        let next = dest_dir.join(next_name);
        if !next.exists() {
            return next;
        }
    }
    dest_dir.join(format!("{}_{}", name, now_ms()))
}

fn copy_file_buffered(src: &Path, dst: &Path, buf: &mut [u8]) -> io::Result<u64> {
    let mut reader = File::open(src)?;
    let mut writer = File::create(dst)?;
    let mut total = 0u64;
    loop {
        let n = reader.read(buf)?;
        if n == 0 {
            break;
        }
        writer.write_all(&buf[..n])?;
        total += n as u64;
    }
    writer.flush()?;
    Ok(total)
}

fn copy_recursive(src: &Path, dst: &Path, buf: &mut [u8]) -> io::Result<u64> {
    let meta = fs::symlink_metadata(src)?;
    if meta.is_dir() {
        // Prevent copying a directory into itself.
        if dst.starts_with(src) {
            return Err(io::Error::new(
                io::ErrorKind::InvalidInput,
                "Cannot copy a folder into itself",
            ));
        }
        fs::create_dir_all(dst)?;
        let mut total = 0u64;
        for entry in fs::read_dir(src)? {
            let entry = entry?;
            let child_src = entry.path();
            let child_dst = dst.join(entry.file_name());
            total += copy_recursive(&child_src, &child_dst, buf)?;
        }
        Ok(total)
    } else {
        copy_file_buffered(src, dst, buf)
    }
}

pub fn copy_files(sources: &[String], dest_dir: &str) -> BatchOpResult {
    let dest = Path::new(dest_dir);
    let mut succeeded = Vec::new();
    let mut failed = Vec::new();
    let mut bytes_processed = 0u64;
    let mut buf = vec![0u8; COPY_BUF_SIZE];

    if let Err(e) = fs::create_dir_all(dest) {
        return BatchOpResult {
            succeeded,
            failed: sources
                .iter()
                .map(|s| OpFailure {
                    path: s.clone(),
                    reason: format!("Destination error: {}", e),
                })
                .collect(),
            bytes_processed: 0,
            threads_used: 1,
            gpu: GpuTelemetry::default(),
        };
    }

    for src_str in sources {
        let src = Path::new(src_str);
        let name = match src.file_name().and_then(|n| n.to_str()) {
            Some(n) => n,
            None => {
                failed.push(OpFailure {
                    path: src_str.clone(),
                    reason: "Invalid source path".into(),
                });
                continue;
            }
        };
        let target = resolve_unique_dest(dest, name);
        match copy_recursive(src, &target, &mut buf) {
            Ok(bytes) => {
                bytes_processed += bytes;
                succeeded.push(target.to_string_lossy().into_owned());
            }
            Err(e) => failed.push(OpFailure {
                path: src_str.clone(),
                reason: e.to_string(),
            }),
        }
    }

    BatchOpResult {
        succeeded,
        failed,
        bytes_processed,
        threads_used: 1,
        gpu: scanner::dispatch_cached_gpu(),
    }
}

pub fn move_files(sources: &[String], dest_dir: &str) -> BatchOpResult {
    let dest = Path::new(dest_dir);
    let mut succeeded = Vec::new();
    let mut failed = Vec::new();
    let mut bytes_processed = 0u64;
    let mut buf = vec![0u8; COPY_BUF_SIZE];

    if let Err(e) = fs::create_dir_all(dest) {
        return BatchOpResult {
            succeeded,
            failed: sources
                .iter()
                .map(|s| OpFailure {
                    path: s.clone(),
                    reason: format!("Destination error: {}", e),
                })
                .collect(),
            bytes_processed: 0,
            threads_used: 1,
            gpu: GpuTelemetry::default(),
        };
    }

    for src_str in sources {
        let src = Path::new(src_str);
        let name = match src.file_name().and_then(|n| n.to_str()) {
            Some(n) => n,
            None => {
                failed.push(OpFailure {
                    path: src_str.clone(),
                    reason: "Invalid source path".into(),
                });
                continue;
            }
        };
        let target = resolve_unique_dest(dest, name);
        if target.starts_with(src) {
            failed.push(OpFailure {
                path: src_str.clone(),
                reason: "Cannot move a folder into itself".into(),
            });
            continue;
        }
        // Fast O(1) rename on same mount; fallback to copy + delete across mounts.
        if fs::rename(src, &target).is_ok() {
            let sz = fs::symlink_metadata(&target).map(|m| m.len()).unwrap_or(0);
            bytes_processed += sz;
            succeeded.push(target.to_string_lossy().into_owned());
        } else {
            match copy_recursive(src, &target, &mut buf) {
                Ok(bytes) => {
                    let del_res = if src.is_dir() {
                        fs::remove_dir_all(src)
                    } else {
                        fs::remove_file(src)
                    };
                    match del_res {
                        Ok(_) => {
                            bytes_processed += bytes;
                            succeeded.push(target.to_string_lossy().into_owned());
                        }
                        Err(e) => failed.push(OpFailure {
                            path: src_str.clone(),
                            reason: format!("Copied but failed removing source: {}", e),
                        }),
                    }
                }
                Err(e) => failed.push(OpFailure {
                    path: src_str.clone(),
                    reason: e.to_string(),
                }),
            }
        }
    }

    scanner::remove_paths_from_cache(sources);
    BatchOpResult {
        succeeded,
        failed,
        bytes_processed,
        threads_used: 1,
        gpu: scanner::dispatch_cached_gpu(),
    }
}

fn dir_size_bytes(path: &Path) -> (u64, u64, u64) {
    let mut stack = vec![path.to_path_buf()];
    let mut files = 0u64;
    let mut dirs = 0u64;
    let mut bytes = 0u64;
    while let Some(cur) = stack.pop() {
        if let Ok(rd) = fs::read_dir(&cur) {
            for item in rd.filter_map(Result::ok) {
                let p = item.path();
                if let Ok(m) = fs::symlink_metadata(&p) {
                    if m.is_dir() {
                        dirs += 1;
                        stack.push(p);
                    } else {
                        files += 1;
                        bytes += m.len();
                    }
                }
            }
        }
    }
    (files, dirs, bytes)
}

fn trash_dirs(trash_root: &str) -> (PathBuf, PathBuf) {
    let root = PathBuf::from(trash_root);
    (root.join("files"), root.join("meta"))
}

pub fn delete_files(sources: &[String], move_to_trash: bool, trash_root: &str) -> BatchOpResult {
    let (files_dir, meta_dir) = trash_dirs(trash_root);
    if move_to_trash {
        let _ = fs::create_dir_all(&files_dir);
        let _ = fs::create_dir_all(&meta_dir);
    }

    // Execute deletions / trash moves in parallel across all CPU cores with Rayon.
    let results: Vec<Result<(String, u64), OpFailure>> = sources
        .par_iter()
        .enumerate()
        .map(|(idx, src_str)| {
            let src = Path::new(src_str);
            let meta = fs::symlink_metadata(src).map_err(|e| OpFailure {
                path: src_str.clone(),
                reason: e.to_string(),
            })?;
            let is_dir = meta.is_dir();
            let size = if is_dir {
                dir_size_bytes(src).2
            } else {
                meta.len()
            };

            if !move_to_trash {
                let res = if is_dir {
                    fs::remove_dir_all(src)
                } else {
                    fs::remove_file(src)
                };
                return res
                    .map(|_| (src_str.clone(), size))
                    .map_err(|e| OpFailure {
                        path: src_str.clone(),
                        reason: e.to_string(),
                    });
            }

            let name = src
                .file_name()
                .and_then(|n| n.to_str())
                .unwrap_or("item")
                .to_string();
            let ts = now_ms();
            let id = format!("{}_{}", ts, idx);
            let stored_path = files_dir.join(format!("{}_{}", id, name));

            let moved = if fs::rename(src, &stored_path).is_ok() {
                Ok(())
            } else {
                let mut local_buf = vec![0u8; COPY_BUF_SIZE];
                copy_recursive(src, &stored_path, &mut local_buf).and_then(|_| {
                    if is_dir {
                        fs::remove_dir_all(src)
                    } else {
                        fs::remove_file(src)
                    }
                })
            };

            moved
                .map(|_| {
                    let item = TrashItem {
                        id: id.clone(),
                        original_path: src_str.clone(),
                        original_name: name,
                        stored_path: stored_path.to_string_lossy().into_owned(),
                        is_dir,
                        size,
                        deleted_at_ms: ts,
                    };
                    if let Ok(json) = serde_json::to_string(&item) {
                        let _ = fs::write(meta_dir.join(format!("{}.json", id)), json);
                    }
                    (src_str.clone(), size)
                })
                .map_err(|e| OpFailure {
                    path: src_str.clone(),
                    reason: e.to_string(),
                })
        })
        .collect();

    let mut succeeded = Vec::new();
    let mut failed = Vec::new();
    let mut bytes_processed = 0u64;
    for r in results {
        match r {
            Ok((p, sz)) => {
                bytes_processed += sz;
                succeeded.push(p);
            }
            Err(f) => failed.push(f),
        }
    }

    // Keep RAM index cache synchronized and recompute GPU telemetry heatmap cleanly.
    scanner::remove_paths_from_cache(&succeeded);
    let gpu = scanner::dispatch_cached_gpu();

    BatchOpResult {
        succeeded,
        failed,
        bytes_processed,
        threads_used: rayon::current_num_threads(),
        gpu,
    }
}

pub fn list_trash(trash_root: &str) -> Vec<TrashItem> {
    let (_, meta_dir) = trash_dirs(trash_root);
    let mut items = Vec::new();
    if let Ok(rd) = fs::read_dir(&meta_dir) {
        for entry in rd.filter_map(Result::ok) {
            if let Ok(raw) = fs::read_to_string(entry.path()) {
                if let Ok(item) = serde_json::from_str::<TrashItem>(&raw) {
                    items.push(item);
                }
            }
        }
    }
    items.sort_by(|a, b| b.deleted_at_ms.cmp(&a.deleted_at_ms));
    items
}

pub fn count_trash_items(trash_root: &str) -> u64 {
    let (_, meta_dir) = trash_dirs(trash_root);
    fs::read_dir(meta_dir)
        .map(|rd| rd.filter_map(Result::ok).count() as u64)
        .unwrap_or(0)
}

pub fn restore_trash(ids: &[String], trash_root: &str) -> BatchOpResult {
    let (_, meta_dir) = trash_dirs(trash_root);
    let mut succeeded = Vec::new();
    let mut failed = Vec::new();
    let mut bytes_processed = 0u64;
    let mut buf = vec![0u8; COPY_BUF_SIZE];

    for id in ids {
        let meta_file = meta_dir.join(format!("{}.json", id));
        let raw = match fs::read_to_string(&meta_file) {
            Ok(r) => r,
            Err(e) => {
                failed.push(OpFailure {
                    path: id.clone(),
                    reason: e.to_string(),
                });
                continue;
            }
        };
        let item: TrashItem = match serde_json::from_str(&raw) {
            Ok(i) => i,
            Err(e) => {
                failed.push(OpFailure {
                    path: id.clone(),
                    reason: e.to_string(),
                });
                continue;
            }
        };
        let stored = Path::new(&item.stored_path);
        let orig = Path::new(&item.original_path);
        let parent = orig.parent().unwrap_or_else(|| Path::new("/"));
        let _ = fs::create_dir_all(parent);
        let target = resolve_unique_dest(parent, &item.original_name);

        let restored = if fs::rename(stored, &target).is_ok() {
            Ok(())
        } else {
            copy_recursive(stored, &target, &mut buf).and_then(|_| {
                if item.is_dir {
                    fs::remove_dir_all(stored)
                } else {
                    fs::remove_file(stored)
                }
            })
        };

        match restored {
            Ok(_) => {
                let _ = fs::remove_file(&meta_file);
                bytes_processed += item.size;
                succeeded.push(target.to_string_lossy().into_owned());
            }
            Err(e) => failed.push(OpFailure {
                path: id.clone(),
                reason: e.to_string(),
            }),
        }
    }

    BatchOpResult {
        succeeded,
        failed,
        bytes_processed,
        threads_used: 1,
        gpu: scanner::dispatch_cached_gpu(),
    }
}

pub fn empty_trash(ids: &[String], trash_root: &str) -> BatchOpResult {
    let (_, meta_dir) = trash_dirs(trash_root);
    let mut succeeded = Vec::new();
    let mut failed = Vec::new();
    let mut bytes_processed = 0u64;

    let target_ids: Vec<String> = if ids.is_empty() {
        list_trash(trash_root).into_iter().map(|t| t.id).collect()
    } else {
        ids.to_vec()
    };

    for id in target_ids {
        let meta_file = meta_dir.join(format!("{}.json", id));
        if let Ok(raw) = fs::read_to_string(&meta_file) {
            if let Ok(item) = serde_json::from_str::<TrashItem>(&raw) {
                let stored = Path::new(&item.stored_path);
                let res = if !stored.exists() {
                    Ok(())
                } else if item.is_dir {
                    fs::remove_dir_all(stored)
                } else {
                    fs::remove_file(stored)
                };
                match res {
                    Ok(_) => {
                        let _ = fs::remove_file(&meta_file);
                        bytes_processed += item.size;
                        succeeded.push(item.original_name);
                    }
                    Err(e) => failed.push(OpFailure {
                        path: id,
                        reason: e.to_string(),
                    }),
                }
            }
        }
    }

    BatchOpResult {
        succeeded,
        failed,
        bytes_processed,
        threads_used: 1,
        gpu: scanner::dispatch_cached_gpu(),
    }
}

pub fn rename_item(path: &str, new_name: &str) -> Result<String, String> {
    let clean = new_name.trim();
    if clean.is_empty() || clean.contains('/') || clean.contains('\\') {
        return Err("Invalid file or folder name".to_string());
    }
    let src = Path::new(path);
    let parent = src.parent().ok_or_else(|| "Missing parent directory".to_string())?;
    let dst = parent.join(clean);
    if dst.exists() {
        return Err(format!("'{}' already exists", clean));
    }
    fs::rename(src, &dst).map_err(|e| format!("Rename failed: {}", e))?;
    Ok(dst.to_string_lossy().into_owned())
}

pub fn create_folder(parent_path: &str, name: &str) -> Result<String, String> {
    let clean = name.trim();
    if clean.is_empty() || clean.contains('/') || clean.contains('\\') {
        return Err("Invalid folder name".to_string());
    }
    let dst = Path::new(parent_path).join(clean);
    if dst.exists() {
        return Err(format!("Folder '{}' already exists", clean));
    }
    fs::create_dir_all(&dst).map_err(|e| format!("Create folder failed: {}", e))?;
    Ok(dst.to_string_lossy().into_owned())
}

fn add_path_to_zip(
    writer: &mut ZipWriter<File>,
    base_dir: &Path,
    current: &Path,
    options: SimpleFileOptions,
    buf: &mut [u8],
) -> Result<u64, String> {
    let rel = current
        .strip_prefix(base_dir)
        .unwrap_or(current)
        .to_string_lossy()
        .replace('\\', "/");
    let meta = fs::symlink_metadata(current).map_err(|e| e.to_string())?;
    if meta.is_dir() {
        if !rel.is_empty() {
            writer
                .add_directory(format!("{}/", rel), options)
                .map_err(|e| e.to_string())?;
        }
        let mut total = 0u64;
        for entry in fs::read_dir(current).map_err(|e| e.to_string())? {
            let entry = entry.map_err(|e| e.to_string())?;
            total += add_path_to_zip(writer, base_dir, &entry.path(), options, buf)?;
        }
        Ok(total)
    } else {
        writer.start_file(&rel, options).map_err(|e| e.to_string())?;
        let mut f = File::open(current).map_err(|e| e.to_string())?;
        let mut total = 0u64;
        loop {
            let n = f.read(buf).map_err(|e| e.to_string())?;
            if n == 0 {
                break;
            }
            writer.write_all(&buf[..n]).map_err(|e| e.to_string())?;
            total += n as u64;
        }
        Ok(total)
    }
}

pub fn compress_zip(sources: &[String], dest_zip_path: &str) -> Result<u64, String> {
    let zip_file = File::create(dest_zip_path).map_err(|e| format!("Create zip failed: {}", e))?;
    let mut writer = ZipWriter::new(zip_file);
    let options = SimpleFileOptions::default().compression_method(CompressionMethod::Deflated);
    let mut buf = vec![0u8; COPY_BUF_SIZE];
    let mut total = 0u64;

    for src_str in sources {
        let src = Path::new(src_str);
        let base = src.parent().unwrap_or_else(|| Path::new("/"));
        total += add_path_to_zip(&mut writer, base, src, options, &mut buf)?;
    }
    writer.finish().map_err(|e| e.to_string())?;
    Ok(total)
}

/// Safe ZIP extraction that guards against Zip-Slip (`..` / absolute paths).
fn sanitize_zip_rel_path(name: &str) -> Option<PathBuf> {
    let mut out = PathBuf::new();
    for comp in Path::new(name).components() {
        match comp {
            Component::Normal(part) => out.push(part),
            Component::CurDir => {}
            _ => return None,
        }
    }
    if out.as_os_str().is_empty() {
        None
    } else {
        Some(out)
    }
}

pub fn list_zip_contents(zip_path: &str) -> Result<Vec<ZipEntryInfo>, String> {
    let file = File::open(zip_path).map_err(|e| format!("Open zip failed: {}", e))?;
    let mut archive = ZipArchive::new(file).map_err(|e| format!("Invalid zip: {}", e))?;
    let limit = archive.len().min(300);
    let mut out = Vec::with_capacity(limit);
    for i in 0..limit {
        let entry = archive.by_index(i).map_err(|e| e.to_string())?;
        out.push(ZipEntryInfo {
            name: entry.name().to_string(),
            size: entry.size(),
            compressed_size: entry.compressed_size(),
            is_dir: entry.is_dir(),
        });
    }
    Ok(out)
}

pub fn extract_zip(zip_path: &str, dest_dir: &str) -> Result<u64, String> {
    let file = File::open(zip_path).map_err(|e| format!("Open zip failed: {}", e))?;
    let mut archive = ZipArchive::new(file).map_err(|e| format!("Invalid zip: {}", e))?;
    let dest = Path::new(dest_dir);
    fs::create_dir_all(dest).map_err(|e| e.to_string())?;

    let mut extracted_files = 0u64;
    for i in 0..archive.len() {
        let mut entry = archive.by_index(i).map_err(|e| e.to_string())?;
        let rel = match sanitize_zip_rel_path(entry.name()) {
            Some(r) => r,
            None => continue,
        };
        let out_path = dest.join(rel);
        if entry.is_dir() {
            fs::create_dir_all(&out_path).map_err(|e| e.to_string())?;
        } else {
            if let Some(p) = out_path.parent() {
                fs::create_dir_all(p).map_err(|e| e.to_string())?;
            }
            let mut out_file = File::create(&out_path).map_err(|e| e.to_string())?;
            io::copy(&mut entry, &mut out_file).map_err(|e| e.to_string())?;
            extracted_files += 1;
        }
    }
    Ok(extracted_files)
}

pub fn file_details(path_str: &str, compute_hash: bool) -> Result<FileDetails, String> {
    let path = Path::new(path_str);
    let meta = fs::symlink_metadata(path).map_err(|e| format!("Stat failed: {}", e))?;
    let entry = build_file_entry(path, &meta, true);
    let (recursive_files, recursive_dirs, recursive_bytes) = if meta.is_dir() {
        dir_size_bytes(path)
    } else {
        (1, 0, meta.len())
    };
    let readable = fs::File::open(path).is_ok() || meta.is_dir();
    let writable = !meta.permissions().readonly();
    let sha256 = if compute_hash && !meta.is_dir() && meta.len() <= 150 * 1024 * 1024 {
        compute_sha256_file(path).ok()
    } else {
        None
    };

    Ok(FileDetails {
        entry,
        recursive_files,
        recursive_dirs,
        recursive_bytes,
        readable,
        writable,
        sha256,
    })
}

fn tags_file(meta_dir: &str) -> PathBuf {
    Path::new(meta_dir).join("tags.json")
}

pub fn list_tags(meta_dir: &str) -> Vec<TaggedItem> {
    let path = tags_file(meta_dir);
    let raw = match fs::read_to_string(path) {
        Ok(r) => r,
        Err(_) => return Vec::new(),
    };
    let mut items: Vec<TaggedItem> = serde_json::from_str(&raw).unwrap_or_default();
    for item in &mut items {
        let p = Path::new(&item.path);
        item.exists = p.exists();
        if let Ok(m) = fs::symlink_metadata(p) {
            item.is_dir = m.is_dir();
            item.size = if m.is_dir() { 0 } else { m.len() };
        }
    }
    items
}

pub fn toggle_tag(meta_dir: &str, target_path: &str, tag_label: &str) -> Result<bool, String> {
    fs::create_dir_all(meta_dir).map_err(|e| e.to_string())?;
    let mut items = list_tags(meta_dir);
    if let Some(pos) = items.iter().position(|t| t.path == target_path) {
        items.remove(pos);
        let json = serde_json::to_string_pretty(&items).map_err(|e| e.to_string())?;
        fs::write(tags_file(meta_dir), json).map_err(|e| e.to_string())?;
        Ok(false)
    } else {
        let p = Path::new(target_path);
        let name = p
            .file_name()
            .and_then(|n| n.to_str())
            .unwrap_or(target_path)
            .to_string();
        let meta = fs::symlink_metadata(p).ok();
        items.push(TaggedItem {
            path: target_path.to_string(),
            tag: if tag_label.trim().is_empty() {
                "Starred".to_string()
            } else {
                tag_label.to_string()
            },
            added_at_ms: now_ms(),
            exists: p.exists(),
            is_dir: meta.as_ref().map(|m| m.is_dir()).unwrap_or(false),
            size: meta.as_ref().map(|m| if m.is_dir() { 0 } else { m.len() }).unwrap_or(0),
            name,
        });
        let json = serde_json::to_string_pretty(&items).map_err(|e| e.to_string())?;
        fs::write(tags_file(meta_dir), json).map_err(|e| e.to_string())?;
        Ok(true)
    }
}

pub fn write_text_file(path_str: &str, content: &str) -> Result<u64, String> {
    let path = Path::new(path_str);
    if let Some(parent) = path.parent() {
        fs::create_dir_all(parent).map_err(|e| format!("Parent error: {}", e))?;
    }
    fs::write(path, content.as_bytes()).map_err(|e| format!("Write failed: {}", e))?;
    Ok(content.len() as u64)
}

// --- Safe Box (PIN-locked private vault using iterated SHA-256 key derivation + stream cipher) ---

#[derive(serde::Serialize, serde::Deserialize)]
struct SafePinConfig {
    salt_hex: String,
    pin_hash_hex: String,
}

fn safe_dirs(safe_root: &str) -> (PathBuf, PathBuf, PathBuf) {
    let root = PathBuf::from(safe_root);
    (root.join("vault"), root.join("meta"), root.join("pin.json"))
}

fn random_bytes_16() -> [u8; 16] {
    let mut out = [0u8; 16];
    if let Ok(mut f) = File::open("/dev/urandom") {
        if f.read_exact(&mut out).is_ok() {
            return out;
        }
    }
    let nanos = now_ms() as u128;
    let bytes = nanos.to_le_bytes();
    out.copy_from_slice(&bytes);
    out
}

fn to_hex(bytes: &[u8]) -> String {
    bytes.iter().map(|b| format!("{:02x}", b)).collect()
}

fn from_hex(hex: &str) -> Option<[u8; 16]> {
    if hex.len() != 32 {
        return None;
    }
    let mut out = [0u8; 16];
    for i in 0..16 {
        out[i] = u8::from_str_radix(&hex[i * 2..i * 2 + 2], 16).ok()?;
    }
    Some(out)
}

fn derive_key(pin: &str, salt: &[u8]) -> [u8; 32] {
    let mut acc: [u8; 32] = {
        let mut h = Sha256::new();
        h.update(pin.as_bytes());
        h.update(salt);
        h.finalize().into()
    };
    for _ in 0..4000 {
        let mut h = Sha256::new();
        h.update(&acc);
        h.update(salt);
        acc = h.finalize().into();
    }
    acc
}

fn xor_stream_file(src: &Path, dst: &Path, key: &[u8; 32], nonce: &[u8; 16]) -> Result<(), String> {
    let mut reader = File::open(src).map_err(|e| format!("Open error: {}", e))?;
    let mut writer = File::create(dst).map_err(|e| format!("Create error: {}", e))?;
    let mut buf = vec![0u8; COPY_BUF_SIZE];
    let mut counter = 0u64;

    loop {
        let n = reader.read(&mut buf).map_err(|e| format!("Read error: {}", e))?;
        if n == 0 {
            break;
        }
        let mut pos = 0usize;
        while pos < n {
            let mut h = Sha256::new();
            h.update(key);
            h.update(nonce);
            h.update(&counter.to_le_bytes());
            let block: [u8; 32] = h.finalize().into();
            counter += 1;
            let take = (n - pos).min(32);
            for i in 0..take {
                buf[pos + i] ^= block[i];
            }
            pos += take;
        }
        writer
            .write_all(&buf[..n])
            .map_err(|e| format!("Write error: {}", e))?;
    }
    writer.flush().map_err(|e| e.to_string())?;
    Ok(())
}

pub fn safebox_status(safe_root: &str) -> SafeBoxStatus {
    let (_, meta_dir, pin_file) = safe_dirs(safe_root);
    let has_pin = pin_file.exists();
    let mut count = 0u64;
    let mut total_bytes = 0u64;
    if let Ok(rd) = fs::read_dir(meta_dir) {
        for entry in rd.filter_map(Result::ok) {
            if let Ok(raw) = fs::read_to_string(entry.path()) {
                if let Ok(item) = serde_json::from_str::<SafeBoxItem>(&raw) {
                    count += 1;
                    total_bytes += item.size;
                }
            }
        }
    }
    SafeBoxStatus {
        has_pin,
        item_count: count,
        total_bytes,
    }
}

pub fn safebox_setup_pin(safe_root: &str, pin: &str) -> Result<bool, String> {
    let clean = pin.trim();
    if clean.len() < 4 {
        return Err("PIN must be at least 4 characters".to_string());
    }
    let (vault_dir, meta_dir, pin_file) = safe_dirs(safe_root);
    fs::create_dir_all(&vault_dir).map_err(|e| e.to_string())?;
    fs::create_dir_all(&meta_dir).map_err(|e| e.to_string())?;

    let salt = random_bytes_16();
    let key = derive_key(clean, &salt);
    let mut verify_h = Sha256::new();
    verify_h.update(&key);
    verify_h.update(b"sanfile-safe-verify");
    let cfg = SafePinConfig {
        salt_hex: to_hex(&salt),
        pin_hash_hex: to_hex(&verify_h.finalize()),
    };
    let json = serde_json::to_string(&cfg).map_err(|e| e.to_string())?;
    fs::write(pin_file, json).map_err(|e| e.to_string())?;
    Ok(true)
}

fn verify_safe_pin(safe_root: &str, pin: &str) -> Result<[u8; 32], String> {
    let (_, _, pin_file) = safe_dirs(safe_root);
    let raw = fs::read_to_string(pin_file).map_err(|_| "Safe Box PIN is not configured".to_string())?;
    let cfg: SafePinConfig = serde_json::from_str(&raw).map_err(|e| e.to_string())?;
    let salt = from_hex(&cfg.salt_hex).ok_or_else(|| "Corrupt PIN salt".to_string())?;
    let key = derive_key(pin.trim(), &salt);
    let mut verify_h = Sha256::new();
    verify_h.update(&key);
    verify_h.update(b"sanfile-safe-verify");
    if to_hex(&verify_h.finalize()) != cfg.pin_hash_hex {
        return Err("Incorrect PIN".to_string());
    }
    Ok(key)
}

pub fn safebox_list(safe_root: &str, pin: &str) -> Result<Vec<SafeBoxItem>, String> {
    let _ = verify_safe_pin(safe_root, pin)?;
    let (_, meta_dir, _) = safe_dirs(safe_root);
    let mut items = Vec::new();
    if let Ok(rd) = fs::read_dir(meta_dir) {
        for entry in rd.filter_map(Result::ok) {
            if let Ok(raw) = fs::read_to_string(entry.path()) {
                if let Ok(item) = serde_json::from_str::<SafeBoxItem>(&raw) {
                    items.push(item);
                }
            }
        }
    }
    items.sort_by(|a, b| b.locked_at_ms.cmp(&a.locked_at_ms));
    Ok(items)
}

pub fn safebox_lock_files(safe_root: &str, pin: &str, sources: &[String]) -> Result<BatchOpResult, String> {
    let key = verify_safe_pin(safe_root, pin)?;
    let (vault_dir, meta_dir, _) = safe_dirs(safe_root);
    fs::create_dir_all(&vault_dir).map_err(|e| e.to_string())?;
    fs::create_dir_all(&meta_dir).map_err(|e| e.to_string())?;

    let mut succeeded = Vec::new();
    let mut failed = Vec::new();
    let mut bytes_processed = 0u64;

    for (idx, src_str) in sources.iter().enumerate() {
        let src = Path::new(src_str);
        let meta = match fs::symlink_metadata(src) {
            Ok(m) if !m.is_dir() => m,
            Ok(_) => {
                failed.push(OpFailure {
                    path: src_str.clone(),
                    reason: "Select files (folders cannot be locked directly)".into(),
                });
                continue;
            }
            Err(e) => {
                failed.push(OpFailure {
                    path: src_str.clone(),
                    reason: e.to_string(),
                });
                continue;
            }
        };

        let nonce = random_bytes_16();
        let ts = now_ms();
        let id = format!("{}_{}", ts, idx);
        let vault_file = vault_dir.join(format!("{}.sfsafe", id));

        // Store 16-byte nonce in companion `.nonce` or inside metadata id; keeping nonce inside vault header!
        let tmp_enc = vault_dir.join(format!("{}.tmp", id));
        if let Err(e) = xor_stream_file(src, &tmp_enc, &key, &nonce) {
            let _ = fs::remove_file(&tmp_enc);
            failed.push(OpFailure {
                path: src_str.clone(),
                reason: e,
            });
            continue;
        }
        // Prefix 16-byte nonce to vault_file
        let combined_res = (|| -> io::Result<()> {
            let mut out = File::create(&vault_file)?;
            out.write_all(&nonce)?;
            let mut enc_in = File::open(&tmp_enc)?;
            io::copy(&mut enc_in, &mut out)?;
            out.flush()?;
            Ok(())
        })();
        let _ = fs::remove_file(&tmp_enc);

        if let Err(e) = combined_res {
            let _ = fs::remove_file(&vault_file);
            failed.push(OpFailure {
                path: src_str.clone(),
                reason: e.to_string(),
            });
            continue;
        }

        if let Err(e) = fs::remove_file(src) {
            failed.push(OpFailure {
                path: src_str.clone(),
                reason: format!("Encrypted but could not remove original: {}", e),
            });
            continue;
        }

        let name = src
            .file_name()
            .and_then(|n| n.to_str())
            .unwrap_or("file")
            .to_string();
        let ext = extract_extension(&name);
        let item = SafeBoxItem {
            id: id.clone(),
            original_name: name,
            original_path: src_str.clone(),
            vault_file: vault_file.to_string_lossy().into_owned(),
            size: meta.len(),
            locked_at_ms: ts,
            mime_type: guess_mime(&ext, false),
        };
        if let Ok(json) = serde_json::to_string(&item) {
            let _ = fs::write(meta_dir.join(format!("{}.json", id)), json);
        }
        bytes_processed += meta.len();
        succeeded.push(src_str.clone());
    }

    scanner::remove_paths_from_cache(&succeeded);
    Ok(BatchOpResult {
        succeeded,
        failed,
        bytes_processed,
        threads_used: 1,
        gpu: scanner::dispatch_cached_gpu(),
    })
}

pub fn safebox_unlock_files(safe_root: &str, pin: &str, ids: &[String]) -> Result<BatchOpResult, String> {
    let key = verify_safe_pin(safe_root, pin)?;
    let (_, meta_dir, _) = safe_dirs(safe_root);
    let mut succeeded = Vec::new();
    let mut failed = Vec::new();
    let mut bytes_processed = 0u64;

    for id in ids {
        let meta_file = meta_dir.join(format!("{}.json", id));
        let raw = match fs::read_to_string(&meta_file) {
            Ok(r) => r,
            Err(e) => {
                failed.push(OpFailure {
                    path: id.clone(),
                    reason: e.to_string(),
                });
                continue;
            }
        };
        let item: SafeBoxItem = match serde_json::from_str(&raw) {
            Ok(i) => i,
            Err(e) => {
                failed.push(OpFailure {
                    path: id.clone(),
                    reason: e.to_string(),
                });
                continue;
            }
        };

        let mut reader = match File::open(&item.vault_file) {
            Ok(f) => f,
            Err(e) => {
                failed.push(OpFailure {
                    path: id.clone(),
                    reason: e.to_string(),
                });
                continue;
            }
        };
        let mut nonce = [0u8; 16];
        if let Err(e) = reader.read_exact(&mut nonce) {
            failed.push(OpFailure {
                path: id.clone(),
                reason: e.to_string(),
            });
            continue;
        }

        let orig = Path::new(&item.original_path);
        let parent = orig.parent().unwrap_or_else(|| Path::new("/"));
        let _ = fs::create_dir_all(parent);
        let target = resolve_unique_dest(parent, &item.original_name);

        let dec_res = (|| -> Result<(), String> {
            let mut writer = File::create(&target).map_err(|e| e.to_string())?;
            let mut buf = vec![0u8; COPY_BUF_SIZE];
            let mut counter = 0u64;
            loop {
                let n = reader.read(&mut buf).map_err(|e| e.to_string())?;
                if n == 0 {
                    break;
                }
                let mut pos = 0usize;
                while pos < n {
                    let mut h = Sha256::new();
                    h.update(&key);
                    h.update(&nonce);
                    h.update(&counter.to_le_bytes());
                    let block: [u8; 32] = h.finalize().into();
                    counter += 1;
                    let take = (n - pos).min(32);
                    for i in 0..take {
                        buf[pos + i] ^= block[i];
                    }
                    pos += take;
                }
                writer.write_all(&buf[..n]).map_err(|e| e.to_string())?;
            }
            writer.flush().map_err(|e| e.to_string())?;
            Ok(())
        })();

        match dec_res {
            Ok(_) => {
                drop(reader);
                let _ = fs::remove_file(&item.vault_file);
                let _ = fs::remove_file(&meta_file);
                bytes_processed += item.size;
                succeeded.push(target.to_string_lossy().into_owned());
            }
            Err(e) => failed.push(OpFailure {
                path: id.clone(),
                reason: e,
            }),
        }
    }

    Ok(BatchOpResult {
        succeeded,
        failed,
        bytes_processed,
        threads_used: 1,
        gpu: scanner::dispatch_cached_gpu(),
    })
}
