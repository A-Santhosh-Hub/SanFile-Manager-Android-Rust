use serde::{Deserialize, Serialize};
use std::path::Path;
use std::time::{SystemTime, UNIX_EPOCH};

/// Standard JSON envelope returned by all JNI entrypoints.
#[derive(Debug, Serialize)]
pub struct ApiResponse<T: Serialize> {
    pub ok: bool,
    pub data: Option<T>,
    pub error: Option<String>,
    pub elapsed_us: u64,
    pub memory_kb: u64,
}

impl<T: Serialize> ApiResponse<T> {
    pub fn success(data: T, elapsed_us: u64) -> Self {
        Self {
            ok: true,
            data: Some(data),
            error: None,
            elapsed_us,
            memory_kb: read_process_rss_kb(),
        }
    }

    pub fn failure(err: impl Into<String>, elapsed_us: u64) -> Self {
        Self {
            ok: false,
            data: None,
            error: Some(err.into()),
            elapsed_us,
            memory_kb: read_process_rss_kb(),
        }
    }
}

/// High-level file category matching Vivo File Manager buckets.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum FileCategory {
    Folder,
    Image,
    Video,
    Audio,
    Document,
    Apk,
    Archive,
    Other,
}

/// Sort criteria supported by the directory and category views.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SortBy {
    Name,
    Date,
    Size,
    Type,
}

impl SortBy {
    pub fn from_str(value: &str) -> Self {
        match value.to_ascii_lowercase().as_str() {
            "date" | "time" | "mtime" => Self::Date,
            "size" => Self::Size,
            "type" | "ext" => Self::Type,
            _ => Self::Name,
        }
    }
}

/// Single file or directory metadata entry.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct FileEntry {
    pub name: String,
    pub path: String,
    pub parent: String,
    pub is_dir: bool,
    pub is_hidden: bool,
    pub size: u64,
    pub modified_ms: u64,
    pub child_count: Option<u64>,
    pub extension: String,
    pub mime_type: String,
    pub category: FileCategory,
    pub source_label: String,
}

/// Directory listing payload.
#[derive(Debug, Serialize)]
pub struct DirectoryListing {
    pub path: String,
    pub entries: Vec<FileEntry>,
    pub total_dirs: u64,
    pub total_files: u64,
    pub total_size: u64,
}

/// Filesystem capacity stats from `statvfs`.
#[derive(Debug, Serialize)]
pub struct StorageStats {
    pub root_path: String,
    pub total_bytes: u64,
    pub available_bytes: u64,
    pub used_bytes: u64,
}

/// Aggregate category counts and byte totals.
#[derive(Debug, Default, Serialize)]
pub struct CategoryCounts {
    pub images: u64,
    pub images_bytes: u64,
    pub videos: u64,
    pub videos_bytes: u64,
    pub audio: u64,
    pub audio_bytes: u64,
    pub documents: u64,
    pub documents_bytes: u64,
    pub apks: u64,
    pub apks_bytes: u64,
    pub archives: u64,
    pub archives_bytes: u64,
}

/// Quick-access app/folder counts matching Vivo File Manager's Quick Access card.
#[derive(Debug, Default, Serialize)]
pub struct QuickAccessCounts {
    pub whatsapp: u64,
    pub telegram: u64,
    pub messenger: u64,
    pub screenshots: u64,
    pub downloads: u64,
}

/// Recent-files group (Day + Source label), matching Vivo File Manager's Recents tab.
#[derive(Debug, Serialize)]
pub struct RecentGroup {
    pub day_key: String,
    pub day_timestamp_ms: u64,
    pub source_label: String,
    pub items: Vec<FileEntry>,
    pub total_in_group: usize,
}

/// Live OpenGL ES 3.1 GPU compute telemetry + 64-bin storage density heatmap.
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct GpuTelemetry {
    pub gpu_active: bool,
    pub gpu_renderer: String,
    pub gpu_vendor: String,
    pub gpu_version: String,
    pub gpu_elapsed_ms: f64,
    pub gpu_workgroups: u32,
    pub max_compute_invocations: i32,
    pub gpu_heatmap: Vec<u8>,
}

/// Complete overview payload returned by `nativeScanOverview`.
#[derive(Debug, Serialize)]
pub struct ScanOverview {
    pub storage: StorageStats,
    pub categories: CategoryCounts,
    pub quick_access: QuickAccessCounts,
    pub trash_count: u64,
    pub tag_count: u64,
    pub recent_groups: Vec<RecentGroup>,
    pub total_files_scanned: u64,
    pub total_dirs_scanned: u64,
    pub scan_elapsed_ms: f64,
    pub files_per_sec: f64,
    pub threads_used: usize,
    #[serde(default)]
    pub gpu: GpuTelemetry,
}

/// Search response payload.
#[derive(Debug, Serialize)]
pub struct SearchResult {
    pub query: String,
    pub items: Vec<FileEntry>,
    pub total_matched: usize,
    pub truncated: bool,
}

/// Duplicate group for Storage Cleaner.
#[derive(Debug, Serialize)]
pub struct DuplicateGroup {
    pub sha256: String,
    pub file_size: u64,
    pub wasted_bytes: u64,
    pub files: Vec<FileEntry>,
}

/// Storage cleanup scan summary (all-core full discovery + GPU compute analytics).
#[derive(Debug, Serialize)]
pub struct CleanupReport {
    pub all_files: Vec<FileEntry>,
    pub duplicate_groups: Vec<DuplicateGroup>,
    pub empty_folders: Vec<FileEntry>,
    pub junk_reclaimable_bytes: u64,
    pub large_files_bytes: u64,
    pub reclaimable_bytes: u64,
    pub total_files_scanned: u64,
    pub scan_elapsed_ms: f64,
    pub threads_used: usize,
    #[serde(default)]
    pub gpu: GpuTelemetry,
}

/// Entry inside a ZIP archive.
#[derive(Debug, Serialize)]
pub struct ZipEntryInfo {
    pub name: String,
    pub size: u64,
    pub compressed_size: u64,
    pub is_dir: bool,
}

/// Encrypted Safe Box item metadata.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SafeBoxItem {
    pub id: String,
    pub original_name: String,
    pub original_path: String,
    pub vault_file: String,
    pub size: u64,
    pub locked_at_ms: u64,
    pub mime_type: String,
}

#[derive(Debug, Serialize)]
pub struct SafeBoxStatus {
    pub has_pin: bool,
    pub item_count: u64,
    pub total_bytes: u64,
}

/// Trashed item metadata stored inside `<trash_root>/meta`.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TrashItem {
    pub id: String,
    pub original_path: String,
    pub original_name: String,
    pub stored_path: String,
    pub is_dir: bool,
    pub size: u64,
    pub deleted_at_ms: u64,
}

/// Detailed file/directory properties including SHA-256 hash.
#[derive(Debug, Serialize)]
pub struct FileDetails {
    pub entry: FileEntry,
    pub recursive_files: u64,
    pub recursive_dirs: u64,
    pub recursive_bytes: u64,
    pub readable: bool,
    pub writable: bool,
    pub sha256: Option<String>,
}

/// Tag / Favorite record.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TaggedItem {
    pub path: String,
    pub tag: String,
    pub added_at_ms: u64,
    pub exists: bool,
    pub is_dir: bool,
    pub size: u64,
    pub name: String,
}

/// Result for batch copy / move / delete / restore / zip operations.
#[derive(Debug, Serialize)]
pub struct BatchOpResult {
    pub succeeded: Vec<String>,
    pub failed: Vec<OpFailure>,
    pub bytes_processed: u64,
    #[serde(default)]
    pub threads_used: usize,
    #[serde(default)]
    pub gpu: GpuTelemetry,
}

#[derive(Debug, Serialize)]
pub struct OpFailure {
    pub path: String,
    pub reason: String,
}

/// Engine info + live benchmark metrics for educational & comparison display.
#[derive(Debug, Serialize)]
pub struct EngineInfo {
    pub engine_name: String,
    pub rust_edition: String,
    pub target_arch: String,
    pub cpu_cores: usize,
    pub allocator: String,
    pub rss_kb: u64,
    pub features: Vec<String>,
    #[serde(default)]
    pub gpu: GpuTelemetry,
}

#[derive(Debug, Serialize)]
pub struct BenchmarkReport {
    pub files_scanned: u64,
    pub dirs_scanned: u64,
    pub total_bytes_indexed: u64,
    pub parallel_scan_ms: f64,
    pub single_thread_scan_ms: f64,
    pub speedup_ratio: f64,
    pub sort_ms: f64,
    pub sha256_throughput_mb_s: f64,
    pub peak_rss_kb: u64,
    pub threads_used: usize,
    #[serde(default)]
    pub gpu: GpuTelemetry,
}

const IMAGE_EXTS: &[&str] = &["jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif", "dng", "svg"];
const VIDEO_EXTS: &[&str] = &["mp4", "mkv", "mov", "avi", "webm", "3gp", "flv", "wmv", "m4v", "ts"];
const AUDIO_EXTS: &[&str] = &["mp3", "wav", "flac", "aac", "ogg", "opus", "m4a", "wma", "amr", "mid"];
const DOC_EXTS: &[&str] = &[
    "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv",
    "rtf", "odt", "ods", "odp", "epub",
];
const ARCHIVE_EXTS: &[&str] = &["zip", "rar", "7z", "tar", "gz", "bz2", "xz", "tgz", "zst"];

pub fn now_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}

pub fn extract_extension(name: &str) -> String {
    Path::new(name)
        .extension()
        .and_then(|e| e.to_str())
        .map(|e| e.to_ascii_lowercase())
        .unwrap_or_default()
}

pub fn classify_extension(ext: &str, is_dir: bool) -> FileCategory {
    if is_dir {
        return FileCategory::Folder;
    }
    if IMAGE_EXTS.contains(&ext) {
        FileCategory::Image
    } else if VIDEO_EXTS.contains(&ext) {
        FileCategory::Video
    } else if AUDIO_EXTS.contains(&ext) {
        FileCategory::Audio
    } else if DOC_EXTS.contains(&ext) {
        FileCategory::Document
    } else if ext == "apk" || ext == "apks" || ext == "xapk" {
        FileCategory::Apk
    } else if ARCHIVE_EXTS.contains(&ext) {
        FileCategory::Archive
    } else {
        FileCategory::Other
    }
}

pub fn guess_mime(ext: &str, is_dir: bool) -> String {
    if is_dir {
        return "inode/directory".to_string();
    }
    match ext {
        "jpg" | "jpeg" => "image/jpeg",
        "png" => "image/png",
        "webp" => "image/webp",
        "gif" => "image/gif",
        "heic" | "heif" => "image/heif",
        "svg" => "image/svg+xml",
        "mp4" | "m4v" => "video/mp4",
        "mkv" => "video/x-matroska",
        "webm" => "video/webm",
        "mov" => "video/quicktime",
        "avi" => "video/x-msvideo",
        "3gp" => "video/3gpp",
        "mp3" => "audio/mpeg",
        "wav" => "audio/wav",
        "flac" => "audio/flac",
        "ogg" | "opus" => "audio/ogg",
        "m4a" | "aac" => "audio/mp4",
        "pdf" => "application/pdf",
        "txt" | "md" | "log" | "rs" | "kt" | "java" | "py"
        | "hlsl" | "hlsli" | "fx" | "glsl" | "vert" | "frag" | "comp" | "wgsl" | "agsl"
        | "c" | "cpp" | "h" => "text/plain",
        "json" => "application/json",
        "xml" => "text/xml",
        "html" | "htm" => "text/html",
        "csv" => "text/csv",
        "doc" => "application/msword",
        "docx" => "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xls" => "application/vnd.ms-excel",
        "xlsx" => "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "ppt" => "application/vnd.ms-powerpoint",
        "pptx" => "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "apk" => "application/vnd.android.package-archive",
        "zip" => "application/zip",
        "rar" => "application/vnd.rar",
        "7z" => "application/x-7z-compressed",
        "tar" => "application/x-tar",
        "gz" => "application/gzip",
        _ => "application/octet-stream",
    }
    .to_string()
}

/// Derive a human-friendly source label (e.g., "Screenshots", "WhatsApp", "Downloads")
/// from a file's path relative to internal storage, mirroring Vivo File Manager.
pub fn derive_source_label(path: &str) -> String {
    let lower = path.to_ascii_lowercase();
    if lower.contains("/screenshots/") {
        "Screenshots".to_string()
    } else if lower.contains("/whatsapp/") || lower.contains("com.whatsapp") {
        "WhatsApp".to_string()
    } else if lower.contains("/telegram/") || lower.contains("org.telegram") {
        "Telegram".to_string()
    } else if lower.contains("/messenger/") {
        "Messenger".to_string()
    } else if lower.contains("/download/") || lower.ends_with("/download") {
        "Downloads".to_string()
    } else if lower.contains("/dcim/camera/") {
        "Camera".to_string()
    } else if lower.contains("/documents/") {
        "Documents".to_string()
    } else if lower.contains("/music/") {
        "Music".to_string()
    } else if lower.contains("/movies/") {
        "Movies".to_string()
    } else {
        "Phone storage".to_string()
    }
}

/// Reads resident set size (RSS) in KiB from `/proc/self/status` (`VmRSS`) on Linux/Android.
pub fn read_process_rss_kb() -> u64 {
    #[cfg(any(target_os = "linux", target_os = "android"))]
    {
        if let Ok(content) = std::fs::read_to_string("/proc/self/status") {
            for line in content.lines() {
                if let Some(rest) = line.strip_prefix("VmRSS:") {
                    if let Some(num_str) = rest.split_whitespace().next() {
                        if let Ok(kb) = num_str.parse::<u64>() {
                            return kb;
                        }
                    }
                }
            }
        }
        if let Ok(content) = std::fs::read_to_string("/proc/self/statm") {
            let pages: u64 = content
                .split_whitespace()
                .nth(1)
                .and_then(|s| s.parse().ok())
                .unwrap_or(0);
            let page_size = unsafe { libc::sysconf(libc::_SC_PAGESIZE) };
            let ps = if page_size > 0 { page_size as u64 } else { 4096 };
            return (pages * ps) / 1024;
        }
        0
    }
    #[cfg(not(any(target_os = "linux", target_os = "android")))]
    {
        0
    }
}
