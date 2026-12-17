mod gpu_compute;
mod models;
mod ops;
mod scanner;

use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jint, jstring};
use jni::JNIEnv;
use models::{read_process_rss_kb, ApiResponse, EngineInfo, SortBy};
use serde::Serialize;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::time::Instant;

fn get_str(env: &mut JNIEnv, input: &JString) -> Result<String, String> {
    env.get_string(input)
        .map(|s| s.into())
        .map_err(|e| format!("JNI string error: {}", e))
}

fn to_jstring(env: &mut JNIEnv, value: String) -> jstring {
    env.new_string(value)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

/// Uniform JNI call wrapper: measures execution time, catches Rust panics safely across FFI,
/// and serializes `ApiResponse<T>` JSON for Kotlin.
fn jni_exec<T, F>(env: &mut JNIEnv, f: F) -> jstring
where
    T: Serialize,
    F: FnOnce(&mut JNIEnv) -> Result<T, String>,
{
    let start = Instant::now();
    let result = catch_unwind(AssertUnwindSafe(|| f(env)));
    let elapsed_us = start.elapsed().as_micros() as u64;

    let json = match result {
        Ok(Ok(data)) => serde_json::to_string(&ApiResponse::success(data, elapsed_us))
            .unwrap_or_else(|e| format!(r#"{{"ok":false,"error":"Serialization error: {}"}}"#, e)),
        Ok(Err(err)) => serde_json::to_string(&ApiResponse::<()>::failure(err, elapsed_us))
            .unwrap_or_else(|_| r#"{"ok":false,"error":"Error"}"#.to_string()),
        Err(_) => serde_json::to_string(&ApiResponse::<()>::failure("Native panic caught", elapsed_us))
            .unwrap_or_else(|_| r#"{"ok":false,"error":"Native panic"}"#.to_string()),
    };
    to_jstring(env, json)
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeGetEngineInfo(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    jni_exec(&mut env, |_| {
        let gpu = gpu_compute::probe_gpu();
        Ok(EngineInfo {
            engine_name: "SanFile Rust + GLES 3.1 GPU Core (libsanfile_core.so)".to_string(),
            rust_edition: "2021 (rustc 1.100)".to_string(),
            target_arch: std::env::consts::ARCH.to_string(),
            cpu_cores: rayon::current_num_threads(),
            allocator: "System Allocator (Zero-GC RAII + Hot RAM Index)".to_string(),
            rss_kb: read_process_rss_kb(),
            features: vec![
                "Rayon Parallel Directory Walker & Parallel Delete".into(),
                "OpenGL ES 3.1 Native GPU Compute Shader (SSBO)".into(),
                "AGSL Fragment Shaders on Adreno/Mali GPU".into(),
                "Hot RAM Index Arena + Instant Eviction Sync".into(),
                "2-Stage Size + SHA-256 Deduplicator".into(),
                "Pure-Rust Deflate ZIP + Atomic Move & Trash".into(),
            ],
            gpu,
        })
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeListDirectory(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    show_hidden: jboolean,
    sort_by: JString,
    ascending: jboolean,
) -> jstring {
    jni_exec(&mut env, |env| {
        let p = get_str(env, &path)?;
        let sb = get_str(env, &sort_by)?;
        scanner::list_directory(&p, show_hidden != 0, SortBy::from_str(&sb), ascending != 0)
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeGetStorageStats(
    mut env: JNIEnv,
    _class: JClass,
    root_path: JString,
) -> jstring {
    jni_exec(&mut env, |env| {
        let p = get_str(env, &root_path)?;
        Ok(scanner::get_storage_stats(&p))
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeGetCachedOverview(
    mut env: JNIEnv,
    _class: JClass,
    root_path: JString,
    trash_root: JString,
    meta_dir: JString,
    show_hidden: jboolean,
    tz_offset_secs: jint,
) -> jstring {
    jni_exec(&mut env, |env| {
        let root = get_str(env, &root_path)?;
        let trash = get_str(env, &trash_root)?;
        let meta = get_str(env, &meta_dir)?;
        Ok(scanner::get_cached_overview(
            &root,
            &trash,
            &meta,
            show_hidden != 0,
            tz_offset_secs as i64,
        ))
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeScanOverview(
    mut env: JNIEnv,
    _class: JClass,
    root_path: JString,
    trash_root: JString,
    meta_dir: JString,
    show_hidden: jboolean,
    tz_offset_secs: jint,
) -> jstring {
    jni_exec(&mut env, |env| {
        let root = get_str(env, &root_path)?;
        let trash = get_str(env, &trash_root)?;
        let meta = get_str(env, &meta_dir)?;
        Ok(scanner::scan_overview(
            &root,
            &trash,
            &meta,
            show_hidden != 0,
            tz_offset_secs as i64,
        ))
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeListCategory(
    mut env: JNIEnv,
    _class: JClass,
    root_path: JString,
    category: JString,
    show_hidden: jboolean,
    sort_by: JString,
    ascending: jboolean,
) -> jstring {
    jni_exec(&mut env, |env| {
        let root = get_str(env, &root_path)?;
        let cat = get_str(env, &category)?;
        let sb = get_str(env, &sort_by)?;
        Ok(scanner::list_category(
            &root,
            &cat,
            show_hidden != 0,
            SortBy::from_str(&sb),
            ascending != 0,
        ))
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeSearch(
    mut env: JNIEnv,
    _class: JClass,
    root_path: JString,
    query: JString,
    category: JString,
    show_hidden: jboolean,
    max_results: jint,
) -> jstring {
    jni_exec(&mut env, |env| {
        let root = get_str(env, &root_path)?;
        let q = get_str(env, &query)?;
        let cat = get_str(env, &category)?;
        Ok(scanner::search_files(
            &root,
            &q,
            &cat,
            show_hidden != 0,
            max_results.max(1) as usize,
        ))
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeAnalyzeCleanup(
    mut env: JNIEnv,
    _class: JClass,
    root_path: JString,
    show_hidden: jboolean,
) -> jstring {
    jni_exec(&mut env, |env| {
        let root = get_str(env, &root_path)?;
        Ok(scanner::analyze_cleanup(&root, show_hidden != 0))
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeRunBenchmark(
    mut env: JNIEnv,
    _class: JClass,
    root_path: JString,
) -> jstring {
    jni_exec(&mut env, |env| {
        let root = get_str(env, &root_path)?;
        Ok(scanner::run_benchmark(&root))
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeCopyFiles(
    mut env: JNIEnv,
    _class: JClass,
    sources_json: JString,
    dest_dir: JString,
) -> jstring {
    jni_exec(&mut env, |env| {
        let src_json = get_str(env, &sources_json)?;
        let dst = get_str(env, &dest_dir)?;
        let sources: Vec<String> =
            serde_json::from_str(&src_json).map_err(|e| format!("Invalid JSON: {}", e))?;
        let res = ops::copy_files(&sources, &dst);
        scanner::invalidate_cache();
        Ok(res)
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeMoveFiles(
    mut env: JNIEnv,
    _class: JClass,
    sources_json: JString,
    dest_dir: JString,
) -> jstring {
    jni_exec(&mut env, |env| {
        let src_json = get_str(env, &sources_json)?;
        let dst = get_str(env, &dest_dir)?;
        let sources: Vec<String> =
            serde_json::from_str(&src_json).map_err(|e| format!("Invalid JSON: {}", e))?;
        let res = ops::move_files(&sources, &dst);
        scanner::invalidate_cache();
        Ok(res)
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeDeleteFiles(
    mut env: JNIEnv,
    _class: JClass,
    sources_json: JString,
    move_to_trash: jboolean,
    trash_root: JString,
) -> jstring {
    jni_exec(&mut env, |env| {
        let src_json = get_str(env, &sources_json)?;
        let trash = get_str(env, &trash_root)?;
        let sources: Vec<String> =
            serde_json::from_str(&src_json).map_err(|e| format!("Invalid JSON: {}", e))?;
        let res = ops::delete_files(&sources, move_to_trash != 0, &trash);
        scanner::remove_paths_from_cache(&res.succeeded);
        Ok(res)
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeListTrash(
    mut env: JNIEnv,
    _class: JClass,
    trash_root: JString,
) -> jstring {
    jni_exec(&mut env, |env| {
        let trash = get_str(env, &trash_root)?;
        Ok(ops::list_trash(&trash))
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeRestoreTrash(
    mut env: JNIEnv,
    _class: JClass,
    ids_json: JString,
    trash_root: JString,
) -> jstring {
    jni_exec(&mut env, |env| {
        let ids_str = get_str(env, &ids_json)?;
        let trash = get_str(env, &trash_root)?;
        let ids: Vec<String> =
            serde_json::from_str(&ids_str).map_err(|e| format!("Invalid JSON: {}", e))?;
        let res = ops::restore_trash(&ids, &trash);
        scanner::invalidate_cache();
        Ok(res)
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeEmptyTrash(
    mut env: JNIEnv,
    _class: JClass,
    ids_json: JString,
    trash_root: JString,
) -> jstring {
    jni_exec(&mut env, |env| {
        let ids_str = get_str(env, &ids_json)?;
        let trash = get_str(env, &trash_root)?;
        let ids: Vec<String> =
            serde_json::from_str(&ids_str).map_err(|e| format!("Invalid JSON: {}", e))?;
        Ok(ops::empty_trash(&ids, &trash))
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeRename(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    new_name: JString,
) -> jstring {
    jni_exec(&mut env, |env| {
        let p = get_str(env, &path)?;
        let name = get_str(env, &new_name)?;
        let res = ops::rename_item(&p, &name);
        scanner::invalidate_cache();
        res
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeCreateFolder(
    mut env: JNIEnv,
    _class: JClass,
    parent_path: JString,
    name: JString,
) -> jstring {
    jni_exec(&mut env, |env| {
        let p = get_str(env, &parent_path)?;
        let n = get_str(env, &name)?;
        ops::create_folder(&p, &n)
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeCompressZip(
    mut env: JNIEnv,
    _class: JClass,
    sources_json: JString,
    dest_zip: JString,
) -> jstring {
    jni_exec(&mut env, |env| {
        let src_json = get_str(env, &sources_json)?;
        let dst = get_str(env, &dest_zip)?;
        let sources: Vec<String> =
            serde_json::from_str(&src_json).map_err(|e| format!("Invalid JSON: {}", e))?;
        let res = ops::compress_zip(&sources, &dst);
        scanner::invalidate_cache();
        res
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeExtractZip(
    mut env: JNIEnv,
    _class: JClass,
    zip_path: JString,
    dest_dir: JString,
) -> jstring {
    jni_exec(&mut env, |env| {
        let zp = get_str(env, &zip_path)?;
        let dst = get_str(env, &dest_dir)?;
        let res = ops::extract_zip(&zp, &dst);
        scanner::invalidate_cache();
        res
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeListZipContents(
    mut env: JNIEnv,
    _class: JClass,
    zip_path: JString,
) -> jstring {
    jni_exec(&mut env, |env| {
        let zp = get_str(env, &zip_path)?;
        ops::list_zip_contents(&zp)
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeFileDetails(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    compute_hash: jboolean,
) -> jstring {
    jni_exec(&mut env, |env| {
        let p = get_str(env, &path)?;
        ops::file_details(&p, compute_hash != 0)
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeListTags(
    mut env: JNIEnv,
    _class: JClass,
    meta_dir: JString,
) -> jstring {
    jni_exec(&mut env, |env| {
        let m = get_str(env, &meta_dir)?;
        Ok(ops::list_tags(&m))
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeToggleTag(
    mut env: JNIEnv,
    _class: JClass,
    meta_dir: JString,
    path: JString,
    tag: JString,
) -> jstring {
    jni_exec(&mut env, |env| {
        let m = get_str(env, &meta_dir)?;
        let p = get_str(env, &path)?;
        let t = get_str(env, &tag)?;
        ops::toggle_tag(&m, &p, &t)
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeWriteTextFile(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    content: JString,
) -> jstring {
    jni_exec(&mut env, |env| {
        let p = get_str(env, &path)?;
        let c = get_str(env, &content)?;
        let res = ops::write_text_file(&p, &c);
        scanner::invalidate_cache();
        res
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeSafeBoxStatus(
    mut env: JNIEnv,
    _class: JClass,
    safe_root: JString,
) -> jstring {
    jni_exec(&mut env, |env| {
        let sr = get_str(env, &safe_root)?;
        Ok(ops::safebox_status(&sr))
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeSafeBoxSetupPin(
    mut env: JNIEnv,
    _class: JClass,
    safe_root: JString,
    pin: JString,
) -> jstring {
    jni_exec(&mut env, |env| {
        let sr = get_str(env, &safe_root)?;
        let p = get_str(env, &pin)?;
        ops::safebox_setup_pin(&sr, &p)
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeSafeBoxList(
    mut env: JNIEnv,
    _class: JClass,
    safe_root: JString,
    pin: JString,
) -> jstring {
    jni_exec(&mut env, |env| {
        let sr = get_str(env, &safe_root)?;
        let p = get_str(env, &pin)?;
        ops::safebox_list(&sr, &p)
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeSafeBoxLock(
    mut env: JNIEnv,
    _class: JClass,
    safe_root: JString,
    pin: JString,
    sources_json: JString,
) -> jstring {
    jni_exec(&mut env, |env| {
        let sr = get_str(env, &safe_root)?;
        let p = get_str(env, &pin)?;
        let src_json = get_str(env, &sources_json)?;
        let sources: Vec<String> =
            serde_json::from_str(&src_json).map_err(|e| format!("Invalid JSON: {}", e))?;
        let res = ops::safebox_lock_files(&sr, &p, &sources)?;
        scanner::remove_paths_from_cache(&res.succeeded);
        Ok(res)
    })
}

#[no_mangle]
pub extern "system" fn Java_sanstudio_sanfile_com_rust_RustEngine_nativeSafeBoxUnlock(
    mut env: JNIEnv,
    _class: JClass,
    safe_root: JString,
    pin: JString,
    ids_json: JString,
) -> jstring {
    jni_exec(&mut env, |env| {
        let sr = get_str(env, &safe_root)?;
        let p = get_str(env, &pin)?;
        let ids_str = get_str(env, &ids_json)?;
        let ids: Vec<String> =
            serde_json::from_str(&ids_str).map_err(|e| format!("Invalid JSON: {}", e))?;
        let res = ops::safebox_unlock_files(&sr, &p, &ids)?;
        scanner::invalidate_cache();
        Ok(res)
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::fs;
    use std::time::{SystemTime, UNIX_EPOCH};

    fn temp_dir(label: &str) -> std::path::PathBuf {
        let nanos = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap()
            .as_nanos();
        let dir = std::env::temp_dir().join(format!("sanfile_test_{}_{}", label, nanos));
        fs::create_dir_all(&dir).unwrap();
        dir
    }

    #[test]
    fn test_create_rename_copy_move_trash_restore() {
        let root = temp_dir("ops");
        let trash = root.join(".SanFileTrash");
        let sub_a = ops::create_folder(root.to_str().unwrap(), "Alpha").unwrap();
        let file_a = std::path::Path::new(&sub_a).join("hello.txt");
        fs::write(&file_a, b"Rust file manager test payload").unwrap();

        let renamed = ops::rename_item(file_a.to_str().unwrap(), "hello_rust.txt").unwrap();
        assert!(std::path::Path::new(&renamed).exists());

        let sub_b = ops::create_folder(root.to_str().unwrap(), "Beta").unwrap();
        let copy_res = ops::copy_files(&[renamed.clone()], &sub_b);
        assert_eq!(copy_res.succeeded.len(), 1);

        let trash_res = ops::delete_files(&[renamed.clone()], true, trash.to_str().unwrap());
        assert_eq!(trash_res.succeeded.len(), 1);
        assert!(!std::path::Path::new(&renamed).exists());

        let trashed = ops::list_trash(trash.to_str().unwrap());
        assert_eq!(trashed.len(), 1);

        let restore_res = ops::restore_trash(&[trashed[0].id.clone()], trash.to_str().unwrap());
        assert_eq!(restore_res.succeeded.len(), 1);
        assert!(std::path::Path::new(&renamed).exists());

        let _ = fs::remove_dir_all(root);
    }

    #[test]
    fn test_zip_compress_and_extract() {
        let root = temp_dir("zip");
        let src = root.join("notes.md");
        fs::write(&src, b"# SanFile Rust Zip Test").unwrap();
        let zip_path = root.join("archive.zip");
        let bytes = ops::compress_zip(&[src.to_string_lossy().into_owned()], zip_path.to_str().unwrap()).unwrap();
        assert!(bytes > 0);

        let entries = ops::list_zip_contents(zip_path.to_str().unwrap()).unwrap();
        assert_eq!(entries.len(), 1);
        assert_eq!(entries[0].name, "notes.md");

        let out_dir = root.join("extracted");
        let count = ops::extract_zip(zip_path.to_str().unwrap(), out_dir.to_str().unwrap()).unwrap();
        assert_eq!(count, 1);
        assert_eq!(fs::read(out_dir.join("notes.md")).unwrap(), b"# SanFile Rust Zip Test");

        let _ = fs::remove_dir_all(root);
    }

    #[test]
    fn test_cleanup_report_dedup_bytes() {
        let root = temp_dir("cleanup");
        let dup_payload = vec![0x41u8; 4096];
        fs::write(root.join("a.bin"), &dup_payload).unwrap();
        fs::write(root.join("b.bin"), &dup_payload).unwrap();
        fs::write(root.join("temp.tmp"), b"tempdata123").unwrap();
        fs::create_dir_all(root.join("empty_sub")).unwrap();

        let report = scanner::analyze_cleanup(root.to_str().unwrap(), false);
        assert_eq!(report.duplicate_groups.len(), 1);
        assert_eq!(report.empty_folders.len(), 1);
        assert_eq!(report.all_files.len(), 3);
        assert_eq!(report.junk_reclaimable_bytes, 4096 + 11);
        assert_eq!(report.reclaimable_bytes, 4096 + 11);

        let _ = fs::remove_dir_all(root);
    }

    #[test]
    fn test_cached_overview_and_instant_search() {
        let root = temp_dir("cache");
        let meta = root.join(".meta");
        let trash = root.join(".trash");
        fs::write(root.join("photo_vacation.jpg"), vec![1u8; 2048]).unwrap();
        fs::write(root.join("notes.pdf"), vec![2u8; 1024]).unwrap();

        let ov = scanner::scan_overview(
            root.to_str().unwrap(),
            trash.to_str().unwrap(),
            meta.to_str().unwrap(),
            false,
            0,
        );
        assert_eq!(ov.categories.images, 1);
        assert_eq!(ov.categories.documents, 1);

        // Clear memory cache, verify disk cache loads cleanly
        scanner::invalidate_cache();
        let cached = scanner::get_cached_overview(
            root.to_str().unwrap(),
            trash.to_str().unwrap(),
            meta.to_str().unwrap(),
            false,
            0,
        )
        .expect("disk cache should load");
        assert_eq!(cached.categories.images, 1);

        let hits = scanner::search_files(root.to_str().unwrap(), "vacation", "all", false, 50);
        assert_eq!(hits.items.len(), 1);
        assert_eq!(hits.items[0].name, "photo_vacation.jpg");

        let _ = fs::remove_dir_all(root);
    }

    #[test]
    fn test_safebox_encrypt_and_unlock() {
        let root = temp_dir("safebox");
        let safe = root.join("safe");
        let secret_file = root.join("secret_doc.txt");
        let payload = b"Top secret college project Rust vault payload 123456!";
        fs::write(&secret_file, payload).unwrap();

        ops::safebox_setup_pin(safe.to_str().unwrap(), "2468").unwrap();
        assert!(ops::safebox_list(safe.to_str().unwrap(), "0000").is_err());

        let lock_res = ops::safebox_lock_files(
            safe.to_str().unwrap(),
            "2468",
            &[secret_file.to_string_lossy().into_owned()],
        )
        .unwrap();
        assert_eq!(lock_res.succeeded.len(), 1);
        assert!(!secret_file.exists());

        let items = ops::safebox_list(safe.to_str().unwrap(), "2468").unwrap();
        assert_eq!(items.len(), 1);
        assert_eq!(items[0].original_name, "secret_doc.txt");

        let unlock_res = ops::safebox_unlock_files(
            safe.to_str().unwrap(),
            "2468",
            &[items[0].id.clone()],
        )
        .unwrap();
        assert_eq!(unlock_res.succeeded.len(), 1);
        assert_eq!(fs::read(&secret_file).unwrap(), payload);

        let _ = fs::remove_dir_all(root);
    }
}
