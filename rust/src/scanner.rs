use crate::gpu_compute;
use crate::models::{
    classify_extension, derive_source_label, extract_extension, guess_mime, now_ms,
    read_process_rss_kb, BenchmarkReport, CategoryCounts, CleanupReport, DirectoryListing,
    DuplicateGroup, FileCategory, FileEntry, GpuTelemetry, QuickAccessCounts, RecentGroup,
    ScanOverview, SearchResult, SortBy, StorageStats,
};
use crate::ops::{compute_sha256_file, count_trash_items, list_tags};
use rayon::prelude::*;
use sha2::{Digest, Sha256};
use std::collections::{BTreeMap, HashMap, HashSet};
#[cfg(unix)]
use std::ffi::CString;
use std::fs::{self, Metadata};
use std::io::{Read, Seek, SeekFrom};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{OnceLock, RwLock};
use std::time::{Instant, UNIX_EPOCH};

const TRASH_DIR_NAME: &str = ".SanFileTrash";

#[derive(Clone, serde::Serialize, serde::Deserialize)]
struct CachedIndex {
    root_path: String,
    show_hidden: bool,
    files: Vec<FileEntry>,
    dirs_scanned: u64,
    scan_elapsed_ms: f64,
    files_per_sec: f64,
    updated_at_ms: u64,
}

static INDEX_CACHE: OnceLock<RwLock<Option<CachedIndex>>> = OnceLock::new();

fn cache_lock() -> &'static RwLock<Option<CachedIndex>> {
    INDEX_CACHE.get_or_init(|| RwLock::new(None))
}

pub fn remove_paths_from_cache(paths: &[String]) {
    if paths.is_empty() {
        return;
    }
    if let Ok(mut guard) = cache_lock().write() {
        if let Some(ref mut idx) = *guard {
            let remove_set: HashSet<&str> = paths.iter().map(|s| s.as_str()).collect();
            idx.files.retain(|f| !remove_set.contains(f.path.as_str()));
        }
    }
}

pub fn invalidate_cache() {
    if let Ok(mut guard) = cache_lock().write() {
        *guard = None;
    }
}

/// Converts `std::fs::Metadata` into our uniform `FileEntry`.
pub fn build_file_entry(path: &Path, meta: &Metadata, compute_children: bool) -> FileEntry {
    let name = path
        .file_name()
        .map(|n| n.to_string_lossy().into_owned())
        .unwrap_or_else(|| path.to_string_lossy().into_owned());
    let path_str = path.to_string_lossy().into_owned();
    let parent = path
        .parent()
        .map(|p| p.to_string_lossy().into_owned())
        .unwrap_or_default();
    let is_dir = meta.is_dir();
    let is_hidden = name.starts_with('.');
    let modified_ms = meta
        .modified()
        .ok()
        .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0);
    let extension = if is_dir {
        String::new()
    } else {
        extract_extension(&name)
    };
    let category = classify_extension(&extension, is_dir);
    let mime_type = guess_mime(&extension, is_dir);
    let child_count = if is_dir && compute_children {
        fs::read_dir(path)
            .ok()
            .map(|rd| rd.filter_map(Result::ok).take(1000).count() as u64)
    } else {
        None
    };

    FileEntry {
        name,
        path: path_str.clone(),
        parent,
        is_dir,
        is_hidden,
        size: if is_dir { 0 } else { meta.len() },
        modified_ms,
        child_count,
        extension,
        mime_type,
        category,
        source_label: derive_source_label(&path_str),
    }
}

pub fn sort_entries(entries: &mut [FileEntry], sort_by: SortBy, ascending: bool) {
    let cmp_fn = |a: &FileEntry, b: &FileEntry| {
        // Folders always come before files for clean navigation.
        match (a.is_dir, b.is_dir) {
            (true, false) => return std::cmp::Ordering::Less,
            (false, true) => return std::cmp::Ordering::Greater,
            _ => {}
        }
        let ord = match sort_by {
            SortBy::Name => a.name.to_ascii_lowercase().cmp(&b.name.to_ascii_lowercase()),
            SortBy::Date => a.modified_ms.cmp(&b.modified_ms),
            SortBy::Size => a.size.cmp(&b.size),
            SortBy::Type => a
                .extension
                .cmp(&b.extension)
                .then_with(|| a.name.to_ascii_lowercase().cmp(&b.name.to_ascii_lowercase())),
        };
        if ascending {
            ord
        } else {
            ord.reverse()
        }
    };
    if entries.len() >= 128 {
        entries.par_sort_unstable_by(cmp_fn);
    } else {
        entries.sort_by(cmp_fn);
    }
}

pub fn list_directory(
    dir_path: &str,
    show_hidden: bool,
    sort_by: SortBy,
    ascending: bool,
) -> Result<DirectoryListing, String> {
    let path = Path::new(dir_path);
    let rd = fs::read_dir(path).map_err(|e| format!("Failed to read '{}': {}", dir_path, e))?;

    let raw_paths: Vec<PathBuf> = rd.filter_map(Result::ok).map(|e| e.path()).collect();
    let map_entry = |p: &PathBuf| -> Option<FileEntry> {
        let meta = fs::symlink_metadata(p).ok()?;
        if meta.file_type().is_symlink() {
            return None;
        }
        let entry = build_file_entry(p, &meta, true);
        if !show_hidden && entry.is_hidden {
            return None;
        }
        Some(entry)
    };
    let mut entries: Vec<FileEntry> = if raw_paths.len() >= 64 {
        raw_paths.par_iter().filter_map(map_entry).collect()
    } else {
        raw_paths.iter().filter_map(map_entry).collect()
    };

    sort_entries(&mut entries, sort_by, ascending);

    let mut total_dirs = 0u64;
    let mut total_files = 0u64;
    let mut total_size = 0u64;
    for e in &entries {
        if e.is_dir {
            total_dirs += 1;
        } else {
            total_files += 1;
            total_size += e.size;
        }
    }

    Ok(DirectoryListing {
        path: dir_path.to_string(),
        entries,
        total_dirs,
        total_files,
        total_size,
    })
}

pub fn get_storage_stats(root_path: &str) -> StorageStats {
    #[cfg(unix)]
    {
        let c_path = CString::new(root_path).unwrap_or_else(|_| CString::new("/").unwrap());
        let mut stat: libc::statvfs = unsafe { std::mem::zeroed() };
        let rc = unsafe { libc::statvfs(c_path.as_ptr(), &mut stat) };
        if rc == 0 {
            let frag = if stat.f_frsize > 0 {
                stat.f_frsize as u64
            } else {
                stat.f_bsize as u64
            };
            let total_bytes = (stat.f_blocks as u64).saturating_mul(frag);
            let available_bytes = (stat.f_bavail as u64).saturating_mul(frag);
            let used_bytes = total_bytes.saturating_sub((stat.f_bfree as u64).saturating_mul(frag));
            return StorageStats {
                root_path: root_path.to_string(),
                total_bytes,
                available_bytes,
                used_bytes,
            };
        }
    }
    StorageStats {
        root_path: root_path.to_string(),
        total_bytes: 0,
        available_bytes: 0,
        used_bytes: 0,
    }
}

/// Returns true for system/protected Android folders we shouldn't recurse into blindly
/// unless explicitly browsed (`Android/data`, `Android/obb`, `.SanFileTrash`).
fn should_skip_dir_in_scan(path: &Path, show_hidden: bool) -> bool {
    let name = match path.file_name().and_then(|n| n.to_str()) {
        Some(n) => n,
        None => return false,
    };
    if name == TRASH_DIR_NAME {
        return true;
    }
    if !show_hidden && name.starts_with('.') {
        return true;
    }
    let s = path.to_string_lossy();
    // Android 11+ restricts /Android/data and /Android/obb unless special SAF grants exist.
    // Note: /Android/media (WhatsApp/Telegram media!) IS accessible and MUST be scanned!
    s.ends_with("/Android/data") || s.ends_with("/Android/obb") || s.ends_with("\\Android\\data") || s.ends_with("\\Android\\obb")
}

/// Parallel recursive directory walk using `rayon::scope`.
pub fn walk_files_parallel(
    root: &Path,
    show_hidden: bool,
    collect_empty_dirs: bool,
) -> (Vec<FileEntry>, Vec<FileEntry>, u64) {
    let dir_counter = AtomicU64::new(0);
    let (tx_files, rx_files) = std::sync::mpsc::channel::<FileEntry>();
    let (tx_empty, rx_empty) = std::sync::mpsc::channel::<FileEntry>();

    fn visit_dir(
        dir: &Path,
        show_hidden: bool,
        collect_empty_dirs: bool,
        dir_counter: &AtomicU64,
        tx_files: &std::sync::mpsc::Sender<FileEntry>,
        tx_empty: &std::sync::mpsc::Sender<FileEntry>,
    ) {
        dir_counter.fetch_add(1, Ordering::Relaxed);
        let rd = match fs::read_dir(dir) {
            Ok(rd) => rd,
            Err(_) => return,
        };

        let mut subdirs = Vec::new();
        let mut entry_count = 0usize;

        for item in rd.filter_map(Result::ok) {
            let p = item.path();
            let ft = match item.file_type() {
                Ok(ft) => ft,
                Err(_) => continue,
            };
            if ft.is_symlink() {
                continue;
            }
            entry_count += 1;
            if ft.is_dir() {
                if !should_skip_dir_in_scan(&p, show_hidden) {
                    subdirs.push(p);
                }
            } else if let Ok(meta) = item.metadata() {
                let fe = build_file_entry(&p, &meta, false);
                if show_hidden || !fe.is_hidden {
                    let _ = tx_files.send(fe);
                }
            }
        }

        if collect_empty_dirs && entry_count == 0 {
            if let Ok(meta) = fs::symlink_metadata(dir) {
                let _ = tx_empty.send(build_file_entry(dir, &meta, false));
            }
        }

        if subdirs.len() >= 2 {
            subdirs.par_iter().for_each(|sub| {
                visit_dir(sub, show_hidden, collect_empty_dirs, dir_counter, tx_files, tx_empty);
            });
        } else {
            for sub in subdirs {
                visit_dir(&sub, show_hidden, collect_empty_dirs, dir_counter, tx_files, tx_empty);
            }
        }
    }

    visit_dir(
        root,
        show_hidden,
        collect_empty_dirs,
        &dir_counter,
        &tx_files,
        &tx_empty,
    );
    drop(tx_files);
    drop(tx_empty);

    let files: Vec<FileEntry> = rx_files.into_iter().collect();
    let empty_dirs: Vec<FileEntry> = rx_empty.into_iter().collect();
    (files, empty_dirs, dir_counter.load(Ordering::Relaxed))
}

fn format_day_key(timestamp_ms: u64, tz_offset_secs: i64) -> (String, u64) {
    // Convert Unix ms to local day bucket using device timezone offset.
    let local_secs = (timestamp_ms / 1000) as i64 + tz_offset_secs;
    let days_since_epoch = local_secs.div_euclid(86_400);
    let now_local_secs = (now_ms() / 1000) as i64 + tz_offset_secs;
    let today_days = now_local_secs.div_euclid(86_400);
    let day_start_ms = (days_since_epoch as u64).saturating_mul(86_400_000);

    if days_since_epoch == today_days {
        return ("Today".to_string(), day_start_ms);
    }
    if days_since_epoch + 1 == today_days {
        return ("Yesterday".to_string(), day_start_ms);
    }

    let z = days_since_epoch + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = (z - era * 146_097) as u64;
    let yoe = (doe - doe / 1460 + doe / 36524 - doe / 146_096) / 365;
    let y = (yoe as i64) + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    let year = y + if m <= 2 { 1 } else { 0 };

    let month_name = match m {
        1 => "January",
        2 => "February",
        3 => "March",
        4 => "April",
        5 => "May",
        6 => "June",
        7 => "July",
        8 => "August",
        9 => "September",
        10 => "October",
        11 => "November",
        12 => "December",
        _ => "Unknown",
    };
    (format!("{} {}, {}", month_name, d, year), day_start_ms)
}

fn build_overview_from_files(
    root_path: &str,
    trash_root: &str,
    meta_dir: &str,
    tz_offset_secs: i64,
    files: &[FileEntry],
    dirs_scanned: u64,
    elapsed_ms: f64,
    files_per_sec: f64,
) -> ScanOverview {
    let mut categories = CategoryCounts::default();
    let mut quick = QuickAccessCounts::default();

    for f in files {
        match f.category {
            FileCategory::Image => {
                categories.images += 1;
                categories.images_bytes += f.size;
            }
            FileCategory::Video => {
                categories.videos += 1;
                categories.videos_bytes += f.size;
            }
            FileCategory::Audio => {
                categories.audio += 1;
                categories.audio_bytes += f.size;
            }
            FileCategory::Document => {
                categories.documents += 1;
                categories.documents_bytes += f.size;
            }
            FileCategory::Apk => {
                categories.apks += 1;
                categories.apks_bytes += f.size;
            }
            FileCategory::Archive => {
                categories.archives += 1;
                categories.archives_bytes += f.size;
            }
            _ => {}
        }

        match f.source_label.as_str() {
            "WhatsApp" => quick.whatsapp += 1,
            "Telegram" => quick.telegram += 1,
            "Messenger" => quick.messenger += 1,
            "Screenshots" => quick.screenshots += 1,
            "Downloads" => quick.downloads += 1,
            _ => {}
        }
    }

    // Files in CachedIndex are already sorted descending by modified_ms.
    let recent_slice = &files[..files.len().min(180)];
    let mut grouped: BTreeMap<(std::cmp::Reverse<u64>, String), (String, u64, Vec<FileEntry>)> =
        BTreeMap::new();

    for item in recent_slice {
        if item.modified_ms == 0 {
            continue;
        }
        let (day_key, day_start_ms) = format_day_key(item.modified_ms, tz_offset_secs);
        let key = (std::cmp::Reverse(day_start_ms), item.source_label.clone());
        let entry = grouped.entry(key).or_insert_with(|| (day_key, day_start_ms, Vec::new()));
        entry.2.push(item.clone());
    }

    let recent_groups: Vec<RecentGroup> = grouped
        .into_iter()
        .take(24)
        .map(|((_, source_label), (day_key, day_timestamp_ms, mut items))| {
            let total_in_group = items.len();
            items.truncate(12);
            RecentGroup {
                day_key,
                day_timestamp_ms,
                source_label,
                items,
                total_in_group,
            }
        })
        .collect();

    let gpu = gpu_compute::dispatch_file_analytics(files, &HashSet::new());

    ScanOverview {
        storage: get_storage_stats(root_path),
        categories,
        quick_access: quick,
        trash_count: count_trash_items(trash_root),
        tag_count: list_tags(meta_dir).len() as u64,
        recent_groups,
        total_files_scanned: files.len() as u64,
        total_dirs_scanned: dirs_scanned,
        scan_elapsed_ms: elapsed_ms,
        files_per_sec,
        threads_used: rayon::current_num_threads(),
        gpu,
    }
}

/// Dispatches an OpenGL ES 3.1 GPU compute pass over the hot in-memory index cache.
pub fn dispatch_cached_gpu() -> GpuTelemetry {
    if let Ok(guard) = cache_lock().read() {
        if let Some(ref idx) = *guard {
            return gpu_compute::dispatch_file_analytics(&idx.files, &HashSet::new());
        }
    }
    gpu_compute::probe_gpu()
}

/// Instantly loads cached index from memory or disk (`index_cache.json`) in a few milliseconds
/// so cold launch displays Recents & Files immediately without blocking on a full disk crawl.
pub fn get_cached_overview(
    root_path: &str,
    trash_root: &str,
    meta_dir: &str,
    show_hidden: bool,
    tz_offset_secs: i64,
) -> Option<ScanOverview> {
    if let Ok(guard) = cache_lock().read() {
        if let Some(ref idx) = *guard {
            if idx.root_path == root_path && idx.show_hidden == show_hidden {
                return Some(build_overview_from_files(
                    root_path,
                    trash_root,
                    meta_dir,
                    tz_offset_secs,
                    &idx.files,
                    idx.dirs_scanned,
                    idx.scan_elapsed_ms,
                    idx.files_per_sec,
                ));
            }
        }
    }

    let cache_path = Path::new(meta_dir).join("index_cache.json");
    let raw = fs::read_to_string(cache_path).ok()?;
    let idx: CachedIndex = serde_json::from_str(&raw).ok()?;
    if idx.root_path != root_path || idx.show_hidden != show_hidden {
        return None;
    }
    let ov = build_overview_from_files(
        root_path,
        trash_root,
        meta_dir,
        tz_offset_secs,
        &idx.files,
        idx.dirs_scanned,
        idx.scan_elapsed_ms,
        idx.files_per_sec,
    );
    if let Ok(mut guard) = cache_lock().write() {
        *guard = Some(idx);
    }
    Some(ov)
}

pub fn scan_overview(
    root_path: &str,
    trash_root: &str,
    meta_dir: &str,
    show_hidden: bool,
    tz_offset_secs: i64,
) -> ScanOverview {
    let start = Instant::now();
    let root = Path::new(root_path);
    let (mut files, _, dirs_scanned) = walk_files_parallel(root, show_hidden, false);
    files.par_sort_unstable_by(|a, b| b.modified_ms.cmp(&a.modified_ms));
    let elapsed_ms = start.elapsed().as_secs_f64() * 1000.0;

    let total_files_scanned = files.len() as u64;
    let files_per_sec = if elapsed_ms > 0.01 {
        (total_files_scanned as f64) / (elapsed_ms / 1000.0)
    } else {
        total_files_scanned as f64
    };

    let ov = build_overview_from_files(
        root_path,
        trash_root,
        meta_dir,
        tz_offset_secs,
        &files,
        dirs_scanned,
        elapsed_ms,
        files_per_sec,
    );

    let cached = CachedIndex {
        root_path: root_path.to_string(),
        show_hidden,
        files,
        dirs_scanned,
        scan_elapsed_ms: elapsed_ms,
        files_per_sec,
        updated_at_ms: now_ms(),
    };
    if let Ok(json) = serde_json::to_string(&cached) {
        let _ = fs::create_dir_all(meta_dir);
        let _ = fs::write(Path::new(meta_dir).join("index_cache.json"), json);
    }
    if let Ok(mut guard) = cache_lock().write() {
        *guard = Some(cached);
    }

    ov
}

pub fn list_category(
    root_path: &str,
    category_key: &str,
    show_hidden: bool,
    sort_by: SortBy,
    ascending: bool,
) -> Vec<FileEntry> {
    let cached_files: Option<Vec<FileEntry>> = cache_lock()
        .read()
        .ok()
        .and_then(|g| g.as_ref().filter(|c| c.root_path == root_path && c.show_hidden == show_hidden).map(|c| c.files.clone()));

    let files = match cached_files {
        Some(f) => f,
        None => walk_files_parallel(Path::new(root_path), show_hidden, false).0,
    };
    let key = category_key.to_ascii_lowercase();

    let mut filtered: Vec<FileEntry> = files
        .into_par_iter()
        .filter(|f| match key.as_str() {
            "images" | "image" => f.category == FileCategory::Image,
            "videos" | "video" => f.category == FileCategory::Video,
            "audio" | "music" => f.category == FileCategory::Audio,
            "documents" | "document" | "docs" => f.category == FileCategory::Document,
            "apks" | "apk" => f.category == FileCategory::Apk,
            "archives" | "archive" => f.category == FileCategory::Archive,
            "whatsapp" => f.source_label == "WhatsApp",
            "telegram" => f.source_label == "Telegram",
            "messenger" => f.source_label == "Messenger",
            "screenshots" => f.source_label == "Screenshots",
            "downloads" => f.source_label == "Downloads",
            "large" => f.size >= 20 * 1024 * 1024,
            "recents" | "all" => true,
            _ => false,
        })
        .collect();

    sort_entries(&mut filtered, sort_by, ascending);
    filtered
}

pub fn search_files(
    root_path: &str,
    query: &str,
    category_filter: &str,
    show_hidden: bool,
    max_results: usize,
) -> SearchResult {
    let q = query.trim().to_ascii_lowercase();
    if q.is_empty() {
        return SearchResult {
            query: query.to_string(),
            items: Vec::new(),
            total_matched: 0,
            truncated: false,
        };
    }

    let cached_files: Option<Vec<FileEntry>> = cache_lock()
        .read()
        .ok()
        .and_then(|g| g.as_ref().filter(|c| c.root_path == root_path && c.show_hidden == show_hidden).map(|c| c.files.clone()));

    let files = match cached_files {
        Some(f) => f,
        None => walk_files_parallel(Path::new(root_path), show_hidden, false).0,
    };
    let cat = category_filter.to_ascii_lowercase();

    let mut matched: Vec<FileEntry> = files
        .into_par_iter()
        .filter(|f| {
            let name_match = f.name.to_ascii_lowercase().contains(&q);
            if !name_match {
                return false;
            }
            match cat.as_str() {
                "" | "all" => true,
                "images" => f.category == FileCategory::Image,
                "videos" => f.category == FileCategory::Video,
                "audio" => f.category == FileCategory::Audio,
                "documents" => f.category == FileCategory::Document,
                "apks" => f.category == FileCategory::Apk,
                "archives" => f.category == FileCategory::Archive,
                _ => true,
            }
        })
        .collect();

    matched.par_sort_unstable_by(|a, b| b.modified_ms.cmp(&a.modified_ms));
    let total_matched = matched.len();
    let truncated = total_matched > max_results;
    matched.truncate(max_results);

    SearchResult {
        query: query.to_string(),
        items: matched,
        total_matched,
        truncated,
    }
}

/// Fast 4 KiB head+tail signature used before full SHA-256 to avoid unnecessary disk reads.
fn partial_signature(path: &Path, size: u64) -> Option<[u8; 32]> {
    let mut file = fs::File::open(path).ok()?;
    let mut hasher = Sha256::new();
    let mut buf = [0u8; 4096];
    let n = file.read(&mut buf).ok()?;
    hasher.update(&buf[..n]);
    if size > 8192 {
        file.seek(SeekFrom::End(-4096)).ok()?;
        let n2 = file.read(&mut buf).ok()?;
        hasher.update(&buf[..n2]);
    }
    Some(hasher.finalize().into())
}

pub fn analyze_cleanup(root_path: &str, show_hidden: bool) -> CleanupReport {
    let start = Instant::now();
    let (mut files, empty_folders, _) = walk_files_parallel(Path::new(root_path), show_hidden, true);
    let total_files_scanned = files.len() as u64;

    // Sort ALL discovered files by size descending so high-GB files surface immediately.
    files.par_sort_unstable_by(|a, b| b.size.cmp(&a.size));

    // Two-stage duplicate detection: group by exact size (> 1 KB), then partial hash, then full SHA-256.
    let mut by_size: HashMap<u64, Vec<&FileEntry>> = HashMap::new();
    for f in &files {
        if f.size > 1024 && f.size <= 512 * 1024 * 1024 {
            by_size.entry(f.size).or_default().push(f);
        }
    }

    let size_candidates: Vec<Vec<&FileEntry>> = by_size
        .into_values()
        .filter(|group| group.len() > 1)
        .collect();

    let mut duplicate_groups: Vec<DuplicateGroup> = size_candidates
        .par_iter()
        .flat_map(|group| {
            let mut by_partial: HashMap<[u8; 32], Vec<&FileEntry>> = HashMap::new();
            for f in group {
                if let Some(sig) = partial_signature(Path::new(&f.path), f.size) {
                    by_partial.entry(sig).or_default().push(f);
                }
            }
            let mut out = Vec::new();
            for (_, pgroup) in by_partial {
                if pgroup.len() < 2 {
                    continue;
                }
                let mut by_full: HashMap<String, Vec<FileEntry>> = HashMap::new();
                for f in pgroup {
                    if let Ok(hash) = compute_sha256_file(Path::new(&f.path)) {
                        by_full.entry(hash).or_default().push(f.clone());
                    }
                }
                for (sha256, dup_files) in by_full {
                    if dup_files.len() > 1 {
                        let file_size = dup_files[0].size;
                        let wasted_bytes = file_size * ((dup_files.len() - 1) as u64);
                        out.push(DuplicateGroup {
                            sha256,
                            file_size,
                            wasted_bytes,
                            files: dup_files,
                        });
                    }
                }
            }
            out
        })
        .collect();

    duplicate_groups.par_sort_unstable_by(|a, b| b.wasted_bytes.cmp(&a.wasted_bytes));
    duplicate_groups.truncate(200);

    // Compute deduplicated reclaimable totals across duplicates, APKs, temp/log files, and large files (>= 20 MB).
    let mut counted_paths: HashSet<String> = HashSet::new();
    let mut junk_reclaimable_bytes = 0u64;
    for g in &duplicate_groups {
        for dup in g.files.iter().skip(1) {
            if counted_paths.insert(dup.path.clone()) {
                junk_reclaimable_bytes += dup.size;
            }
        }
    }
    for f in &files {
        let is_temp = matches!(f.extension.as_str(), "tmp" | "temp" | "bak" | "log" | "cache")
            || f.name.ends_with(".tmp");
        if (f.category == FileCategory::Apk || is_temp) && counted_paths.insert(f.path.clone()) {
            junk_reclaimable_bytes += f.size;
        }
    }

    let mut large_files_bytes = 0u64;
    let mut extra_large_bytes = 0u64;
    for f in &files {
        if f.size >= 20 * 1024 * 1024 {
            large_files_bytes += f.size;
            if counted_paths.insert(f.path.clone()) {
                extra_large_bytes += f.size;
            }
        }
    }
    let reclaimable_bytes = junk_reclaimable_bytes + extra_large_bytes;

    // Populate duplicate marker set in RAM and dispatch parallel OpenGL ES 3.1 GPU Compute shader.
    let dup_paths: HashSet<&str> = duplicate_groups
        .iter()
        .flat_map(|g| g.files.iter().skip(1))
        .map(|f| f.path.as_str())
        .collect();
    let gpu = gpu_compute::dispatch_file_analytics(&files, &dup_paths);

    let scan_elapsed_ms = start.elapsed().as_secs_f64() * 1000.0;

    CleanupReport {
        all_files: files,
        duplicate_groups,
        empty_folders,
        junk_reclaimable_bytes,
        large_files_bytes,
        reclaimable_bytes,
        total_files_scanned,
        scan_elapsed_ms,
        threads_used: rayon::current_num_threads(),
        gpu,
    }
}

/// Runs a reproducible single-threaded vs parallel Rust benchmark on the real device filesystem
/// plus an in-memory SHA-256 throughput test to demonstrate why Rust is fast.
pub fn run_benchmark(root_path: &str) -> BenchmarkReport {
    let root = Path::new(root_path);

    // 1. Single-threaded iterative scan
    let st_start = Instant::now();
    let mut stack = vec![root.to_path_buf()];
    let mut st_files = 0u64;
    let mut st_dirs = 0u64;
    let mut st_bytes = 0u64;
    while let Some(dir) = stack.pop() {
        st_dirs += 1;
        if let Ok(rd) = fs::read_dir(&dir) {
            for item in rd.filter_map(Result::ok) {
                let p = item.path();
                if let Ok(meta) = fs::symlink_metadata(&p) {
                    if meta.file_type().is_symlink() {
                        continue;
                    }
                    if meta.is_dir() {
                        if !should_skip_dir_in_scan(&p, false) {
                            stack.push(p);
                        }
                    } else {
                        st_files += 1;
                        st_bytes += meta.len();
                    }
                }
            }
        }
    }
    let single_thread_scan_ms = st_start.elapsed().as_secs_f64() * 1000.0;

    // 2. Parallel Rayon scan
    let par_start = Instant::now();
    let (mut files, _, dirs_scanned) = walk_files_parallel(root, false, false);
    let parallel_scan_ms = par_start.elapsed().as_secs_f64() * 1000.0;

    let files_scanned = files.len() as u64;
    let total_bytes_indexed: u64 = files.iter().map(|f| f.size).sum();

    // 3. Parallel unstable sort benchmark
    let sort_start = Instant::now();
    files.par_sort_unstable_by(|a, b| b.size.cmp(&a.size));
    let sort_ms = sort_start.elapsed().as_secs_f64() * 1000.0;

    // 4. SHA-256 16 MiB memory throughput benchmark
    let buf = vec![0x5Au8; 16 * 1024 * 1024];
    let hash_start = Instant::now();
    let mut hasher = Sha256::new();
    hasher.update(&buf);
    let _digest = hasher.finalize();
    let hash_secs = hash_start.elapsed().as_secs_f64().max(0.000_001);
    let sha256_throughput_mb_s = 16.0 / hash_secs;

    let speedup_ratio = if parallel_scan_ms > 0.01 {
        single_thread_scan_ms / parallel_scan_ms
    } else {
        1.0
    };

    // Keep unused variables clear
    let _ = (st_files, st_dirs, st_bytes);

    let gpu = gpu_compute::dispatch_file_analytics(&files, &HashSet::new());

    BenchmarkReport {
        files_scanned,
        dirs_scanned,
        total_bytes_indexed,
        parallel_scan_ms,
        single_thread_scan_ms,
        speedup_ratio,
        sort_ms,
        sha256_throughput_mb_s,
        peak_rss_kb: read_process_rss_kb(),
        threads_used: rayon::current_num_threads(),
        gpu,
    }
}
