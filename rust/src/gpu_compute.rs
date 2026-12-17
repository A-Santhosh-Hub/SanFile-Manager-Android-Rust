use crate::models::{now_ms, FileCategory, FileEntry, GpuTelemetry};
use std::collections::HashSet;
use std::time::Instant;

#[repr(C)]
#[derive(Clone, Copy)]
pub struct GpuFileRecord {
    pub size_kb: u32,
    pub age_days: u32,
    pub category_id: u32,
    pub flags: u32,
}

fn build_gpu_records(files: &[FileEntry], dup_paths: &HashSet<&str>) -> Vec<GpuFileRecord> {
    let now = now_ms();
    let mut out = Vec::with_capacity(files.len());
    for f in files {
        let size_kb = ((f.size + 1023) / 1024).min(u32::MAX as u64) as u32;
        let age_ms = now.saturating_sub(f.modified_ms);
        let age_days = (age_ms / 86_400_000).min(u32::MAX as u64) as u32;
        let category_id = match f.category {
            FileCategory::Image => 1,
            FileCategory::Video => 2,
            FileCategory::Audio => 3,
            FileCategory::Document => 4,
            FileCategory::Apk => 5,
            FileCategory::Archive => 6,
            FileCategory::Folder => 7,
            FileCategory::Other => 8,
        };
        let mut flags = 0u32;
        if dup_paths.contains(f.path.as_str()) {
            flags |= 1;
        }
        if matches!(f.extension.as_str(), "tmp" | "temp" | "bak" | "log" | "cache")
            || f.name.ends_with(".tmp")
        {
            flags |= 2;
        }
        if f.category == FileCategory::Apk {
            flags |= 4;
        }
        if matches!(
            f.extension.as_str(),
            "xml" | "json" | "html" | "htm" | "yaml" | "yml" | "toml" | "ini" | "rs" | "kt"
        ) {
            flags |= 8;
        }
        out.push(GpuFileRecord {
            size_kb,
            age_days,
            category_id,
            flags,
        });
    }
    out
}

fn normalize_heatmap(raw_bins: &[u32; 64]) -> Vec<u8> {
    let max_val = raw_bins.iter().copied().max().unwrap_or(0);
    if max_val == 0 {
        return vec![0u8; 64];
    }
    raw_bins
        .iter()
        .map(|&v| {
            let scaled = ((v as f64 / max_val as f64).sqrt() * 255.0).round();
            scaled.clamp(0.0, 255.0) as u8
        })
        .collect()
}

fn cpu_fallback_telemetry(records: &[GpuFileRecord], renderer: &str, gpu_active: bool) -> GpuTelemetry {
    let start = Instant::now();
    let mut bins = [0u32; 64];
    for (idx, r) in records.iter().enumerate() {
        let bin = ((r.category_id.wrapping_mul(11))
            .wrapping_add(r.size_kb % 11)
            .wrapping_add((idx as u32) % 7))
            & 63;
        let w = (r.size_kb / 128).saturating_add(1).min(1000).max(1);
        bins[bin as usize] = bins[bin as usize].saturating_add(w);
    }
    GpuTelemetry {
        gpu_active,
        gpu_renderer: renderer.to_string(),
        gpu_vendor: "CPU Fallback".to_string(),
        gpu_version: "Fallback".to_string(),
        gpu_elapsed_ms: start.elapsed().as_secs_f64() * 1000.0,
        gpu_workgroups: ((records.len() as u32).saturating_add(63)) / 64,
        max_compute_invocations: 0,
        gpu_heatmap: normalize_heatmap(&bins),
    }
}

#[cfg(target_os = "android")]
mod android_gpu {
    use super::{cpu_fallback_telemetry, normalize_heatmap, GpuFileRecord, GpuTelemetry};
    use libc::{c_char, c_int, c_uint, c_void, dlopen, dlsym, RTLD_LOCAL, RTLD_NOW};
    use std::ffi::{CStr, CString};
    use std::sync::{Mutex, OnceLock};
    use std::time::Instant;

    type EglDisplay = *mut c_void;
    type EglConfig = *mut c_void;
    type EglSurface = *mut c_void;
    type EglContext = *mut c_void;
    type EglBoolean = c_uint;

    const EGL_NONE: c_int = 0x3038;
    const EGL_SURFACE_TYPE: c_int = 0x3033;
    const EGL_PBUFFER_BIT: c_int = 0x0001;
    const EGL_RENDERABLE_TYPE: c_int = 0x3040;
    const EGL_OPENGL_ES3_BIT: c_int = 0x0040;
    const EGL_CONTEXT_CLIENT_VERSION: c_int = 0x3098;
    const EGL_WIDTH: c_int = 0x3057;
    const EGL_HEIGHT: c_int = 0x3056;

    const GL_VENDOR: c_uint = 0x1F00;
    const GL_RENDERER: c_uint = 0x1F01;
    const GL_VERSION: c_uint = 0x1F02;
    const GL_COMPILE_STATUS: c_uint = 0x8B81;
    const GL_LINK_STATUS: c_uint = 0x8B82;
    const GL_DYNAMIC_DRAW: c_uint = 0x88E8;
    const GL_MAP_READ_BIT: c_uint = 0x0001;
    const GL_COMPUTE_SHADER: c_uint = 0x91B9;
    const GL_SHADER_STORAGE_BUFFER: c_uint = 0x90D2;
    const GL_SHADER_STORAGE_BARRIER_BIT: c_uint = 0x0000_2000;
    const GL_MAX_COMPUTE_WORK_GROUP_INVOCATIONS: c_uint = 0x90EB;

    const COMPUTE_SHADER_SRC: &str = r#"#version 310 es
layout(local_size_x = 64, local_size_y = 1, local_size_z = 1) in;

struct GpuFileRecord {
    uint size_kb;
    uint age_days;
    uint category_id;
    uint flags;
};

layout(std430, binding = 0) readonly buffer InFiles {
    GpuFileRecord files[];
};

layout(std430, binding = 1) buffer OutTelemetry {
    uint data[];
};

uniform uint u_count;

void main() {
    uint idx = gl_GlobalInvocationID.x;
    if (idx >= u_count) return;
    GpuFileRecord f = files[idx];
    uint score = min(f.size_kb / 1024u, 500u) * 2u;
    if ((f.flags & 1u) != 0u) score += 250u;
    if ((f.flags & 2u) != 0u) score += 180u;
    if ((f.flags & 4u) != 0u) score += 120u;
    data[idx] = score;

    uint bin = ((f.category_id * 11u) + (f.size_kb % 11u) + (idx % 7u)) & 63u;
    uint weight = max(1u, min(f.size_kb / 128u + 1u, 1000u));
    atomicAdd(data[u_count + bin], weight);
}
"#;

    struct GlFns {
        egl_make_current:
            unsafe extern "C" fn(EglDisplay, EglSurface, EglSurface, EglContext) -> EglBoolean,
        gl_get_string: unsafe extern "C" fn(c_uint) -> *const c_char,
        gl_get_integerv: unsafe extern "C" fn(c_uint, *mut c_int),
        gl_use_program: unsafe extern "C" fn(c_uint),
        gl_gen_buffers: unsafe extern "C" fn(c_int, *mut c_uint),
        gl_bind_buffer: unsafe extern "C" fn(c_uint, c_uint),
        gl_buffer_data: unsafe extern "C" fn(c_uint, isize, *const c_void, c_uint),
        gl_bind_buffer_base: unsafe extern "C" fn(c_uint, c_uint, c_uint),
        gl_dispatch_compute: unsafe extern "C" fn(c_uint, c_uint, c_uint),
        gl_memory_barrier: unsafe extern "C" fn(c_uint),
        gl_map_buffer_range: unsafe extern "C" fn(c_uint, isize, isize, c_uint) -> *mut c_void,
        gl_unmap_buffer: unsafe extern "C" fn(c_uint) -> u8,
        gl_uniform1ui: unsafe extern "C" fn(c_int, c_uint),
    }

    struct EgpContext {
        display: EglDisplay,
        surface: EglSurface,
        context: EglContext,
        program: c_uint,
        u_count_loc: c_int,
        ssbo_in: c_uint,
        ssbo_out: c_uint,
        renderer: String,
        vendor: String,
        version: String,
        max_invocations: c_int,
        fns: GlFns,
    }

    // Safety: Access to `EgpContext` is serialized by `GPU_MUTEX` and `eglMakeCurrent`
    // is bound on entry and unbound on drop before releasing the mutex.
    unsafe impl Send for EgpContext {}

    struct CurrentGuard<'a> {
        ctx: &'a EgpContext,
    }

    impl<'a> Drop for CurrentGuard<'a> {
        fn drop(&mut self) {
            unsafe {
                (self.ctx.fns.egl_make_current)(
                    self.ctx.display,
                    std::ptr::null_mut(),
                    std::ptr::null_mut(),
                    std::ptr::null_mut(),
                );
            }
        }
    }

    unsafe fn sym<T>(lib: *mut c_void, fallback_get_proc: Option<unsafe extern "C" fn(*const c_char) -> *mut c_void>, name: &str) -> Option<T> {
        let c_name = CString::new(name).ok()?;
        let mut ptr = dlsym(lib, c_name.as_ptr());
        if ptr.is_null() {
            if let Some(gp) = fallback_get_proc {
                ptr = gp(c_name.as_ptr());
            }
        }
        if ptr.is_null() {
            None
        } else {
            Some(std::mem::transmute_copy(&ptr))
        }
    }

    fn gl_str(gl_get_string: unsafe extern "C" fn(c_uint) -> *const c_char, name: c_uint) -> String {
        unsafe {
            let p = gl_get_string(name);
            if p.is_null() {
                "Unknown GPU".to_string()
            } else {
                CStr::from_ptr(p).to_string_lossy().into_owned()
            }
        }
    }

    fn init_gpu_context() -> Result<EgpContext, String> {
        unsafe {
            let lib_egl_name = CString::new("libEGL.so").unwrap();
            let lib_gles_name = CString::new("libGLESv3.so").unwrap();
            let egl = dlopen(lib_egl_name.as_ptr(), RTLD_NOW | RTLD_LOCAL);
            let gles = dlopen(lib_gles_name.as_ptr(), RTLD_NOW | RTLD_LOCAL);
            if egl.is_null() || gles.is_null() {
                return Err("libEGL.so or libGLESv3.so unavailable".into());
            }

            let egl_get_proc_address: unsafe extern "C" fn(*const c_char) -> *mut c_void =
                sym(egl, None, "eglGetProcAddress").ok_or("eglGetProcAddress missing")?;
            let egl_get_display: unsafe extern "C" fn(*mut c_void) -> EglDisplay =
                sym(egl, Some(egl_get_proc_address), "eglGetDisplay").ok_or("eglGetDisplay missing")?;
            let egl_initialize: unsafe extern "C" fn(EglDisplay, *mut c_int, *mut c_int) -> EglBoolean =
                sym(egl, Some(egl_get_proc_address), "eglInitialize").ok_or("eglInitialize missing")?;
            let egl_choose_config: unsafe extern "C" fn(EglDisplay, *const c_int, *mut EglConfig, c_int, *mut c_int) -> EglBoolean =
                sym(egl, Some(egl_get_proc_address), "eglChooseConfig").ok_or("eglChooseConfig missing")?;
            let egl_create_pbuffer: unsafe extern "C" fn(EglDisplay, EglConfig, *const c_int) -> EglSurface =
                sym(egl, Some(egl_get_proc_address), "eglCreatePbufferSurface").ok_or("eglCreatePbufferSurface missing")?;
            let egl_create_context: unsafe extern "C" fn(EglDisplay, EglConfig, EglContext, *const c_int) -> EglContext =
                sym(egl, Some(egl_get_proc_address), "eglCreateContext").ok_or("eglCreateContext missing")?;
            let egl_make_current: unsafe extern "C" fn(EglDisplay, EglSurface, EglSurface, EglContext) -> EglBoolean =
                sym(egl, Some(egl_get_proc_address), "eglMakeCurrent").ok_or("eglMakeCurrent missing")?;

            let display = egl_get_display(std::ptr::null_mut());
            if display.is_null() || egl_initialize(display, std::ptr::null_mut(), std::ptr::null_mut()) == 0 {
                return Err("eglInitialize failed".into());
            }

            let config_attribs = [
                EGL_SURFACE_TYPE, EGL_PBUFFER_BIT,
                EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
                EGL_NONE,
            ];
            let mut config: EglConfig = std::ptr::null_mut();
            let mut num_configs: c_int = 0;
            if egl_choose_config(display, config_attribs.as_ptr(), &mut config, 1, &mut num_configs) == 0
                || num_configs == 0
            {
                return Err("eglChooseConfig ES3 failed".into());
            }

            let pbuf_attribs = [EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE];
            let surface = egl_create_pbuffer(display, config, pbuf_attribs.as_ptr());

            let ctx_attribs = [EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE];
            let context = egl_create_context(display, config, std::ptr::null_mut(), ctx_attribs.as_ptr());
            if context.is_null() {
                return Err("eglCreateContext ES3 failed".into());
            }

            if egl_make_current(display, surface, surface, context) == 0 {
                return Err("eglMakeCurrent failed".into());
            }

            let gp = Some(egl_get_proc_address);
            let gl_get_string: unsafe extern "C" fn(c_uint) -> *const c_char = sym(gles, gp, "glGetString").ok_or("glGetString")?;
            let gl_get_integerv: unsafe extern "C" fn(c_uint, *mut c_int) = sym(gles, gp, "glGetIntegerv").ok_or("glGetIntegerv")?;
            let gl_create_shader: unsafe extern "C" fn(c_uint) -> c_uint = sym(gles, gp, "glCreateShader").ok_or("glCreateShader")?;
            let gl_shader_source: unsafe extern "C" fn(c_uint, c_int, *const *const c_char, *const c_int) = sym(gles, gp, "glShaderSource").ok_or("glShaderSource")?;
            let gl_compile_shader: unsafe extern "C" fn(c_uint) = sym(gles, gp, "glCompileShader").ok_or("glCompileShader")?;
            let gl_get_shaderiv: unsafe extern "C" fn(c_uint, c_uint, *mut c_int) = sym(gles, gp, "glGetShaderiv").ok_or("glGetShaderiv")?;
            let gl_create_program: unsafe extern "C" fn() -> c_uint = sym(gles, gp, "glCreateProgram").ok_or("glCreateProgram")?;
            let gl_attach_shader: unsafe extern "C" fn(c_uint, c_uint) = sym(gles, gp, "glAttachShader").ok_or("glAttachShader")?;
            let gl_link_program: unsafe extern "C" fn(c_uint) = sym(gles, gp, "glLinkProgram").ok_or("glLinkProgram")?;
            let gl_get_programiv: unsafe extern "C" fn(c_uint, c_uint, *mut c_int) = sym(gles, gp, "glGetProgramiv").ok_or("glGetProgramiv")?;
            let gl_delete_shader: unsafe extern "C" fn(c_uint) = sym(gles, gp, "glDeleteShader").ok_or("glDeleteShader")?;
            let gl_get_uniform_location: unsafe extern "C" fn(c_uint, *const c_char) -> c_int = sym(gles, gp, "glGetUniformLocation").ok_or("glGetUniformLocation")?;
            let gl_use_program: unsafe extern "C" fn(c_uint) = sym(gles, gp, "glUseProgram").ok_or("glUseProgram")?;
            let gl_gen_buffers: unsafe extern "C" fn(c_int, *mut c_uint) = sym(gles, gp, "glGenBuffers").ok_or("glGenBuffers")?;
            let gl_bind_buffer: unsafe extern "C" fn(c_uint, c_uint) = sym(gles, gp, "glBindBuffer").ok_or("glBindBuffer")?;
            let gl_buffer_data: unsafe extern "C" fn(c_uint, isize, *const c_void, c_uint) = sym(gles, gp, "glBufferData").ok_or("glBufferData")?;
            let gl_bind_buffer_base: unsafe extern "C" fn(c_uint, c_uint, c_uint) = sym(gles, gp, "glBindBufferBase").ok_or("glBindBufferBase")?;
            let gl_dispatch_compute: unsafe extern "C" fn(c_uint, c_uint, c_uint) = sym(gles, gp, "glDispatchCompute").ok_or("glDispatchCompute")?;
            let gl_memory_barrier: unsafe extern "C" fn(c_uint) = sym(gles, gp, "glMemoryBarrier").ok_or("glMemoryBarrier")?;
            let gl_map_buffer_range: unsafe extern "C" fn(c_uint, isize, isize, c_uint) -> *mut c_void = sym(gles, gp, "glMapBufferRange").ok_or("glMapBufferRange")?;
            let gl_unmap_buffer: unsafe extern "C" fn(c_uint) -> u8 = sym(gles, gp, "glUnmapBuffer").ok_or("glUnmapBuffer")?;
            let gl_uniform1ui: unsafe extern "C" fn(c_int, c_uint) = sym(gles, gp, "glUniform1ui").ok_or("glUniform1ui")?;

            let renderer = gl_str(gl_get_string, GL_RENDERER);
            let vendor = gl_str(gl_get_string, GL_VENDOR);
            let version = gl_str(gl_get_string, GL_VERSION);
            let mut max_invocations: c_int = 0;
            gl_get_integerv(GL_MAX_COMPUTE_WORK_GROUP_INVOCATIONS, &mut max_invocations);

            let shader = gl_create_shader(GL_COMPUTE_SHADER);
            let src_c = CString::new(COMPUTE_SHADER_SRC).unwrap();
            let src_ptr = src_c.as_ptr();
            gl_shader_source(shader, 1, &src_ptr, std::ptr::null());
            gl_compile_shader(shader);
            let mut ok: c_int = 0;
            gl_get_shaderiv(shader, GL_COMPILE_STATUS, &mut ok);
            if ok == 0 {
                gl_delete_shader(shader);
                egl_make_current(display, std::ptr::null_mut(), std::ptr::null_mut(), std::ptr::null_mut());
                return Err("Compute shader compile failed".into());
            }

            let program = gl_create_program();
            gl_attach_shader(program, shader);
            gl_link_program(program);
            gl_delete_shader(shader);
            gl_get_programiv(program, GL_LINK_STATUS, &mut ok);
            if ok == 0 {
                egl_make_current(display, std::ptr::null_mut(), std::ptr::null_mut(), std::ptr::null_mut());
                return Err("Compute program link failed".into());
            }

            let u_name = CString::new("u_count").unwrap();
            let u_count_loc = gl_get_uniform_location(program, u_name.as_ptr());

            let mut bufs = [0u32; 2];
            gl_gen_buffers(2, bufs.as_mut_ptr());

            egl_make_current(display, std::ptr::null_mut(), std::ptr::null_mut(), std::ptr::null_mut());

            Ok(EgpContext {
                display,
                surface,
                context,
                program,
                u_count_loc,
                ssbo_in: bufs[0],
                ssbo_out: bufs[1],
                renderer,
                vendor,
                version,
                max_invocations,
                fns: GlFns {
                    egl_make_current,
                    gl_get_string,
                    gl_get_integerv,
                    gl_use_program,
                    gl_gen_buffers,
                    gl_bind_buffer,
                    gl_buffer_data,
                    gl_bind_buffer_base,
                    gl_dispatch_compute,
                    gl_memory_barrier,
                    gl_map_buffer_range,
                    gl_unmap_buffer,
                    gl_uniform1ui,
                },
            })
        }
    }

    static GPU_MUTEX: OnceLock<Mutex<Option<EgpContext>>> = OnceLock::new();

    fn with_gpu_context<F, R>(f: F) -> Result<R, String>
    where
        F: FnOnce(&EgpContext) -> Result<R, String>,
    {
        let lock = GPU_MUTEX.get_or_init(|| Mutex::new(init_gpu_context().ok()));
        let mut guard = lock.lock().map_err(|_| "GPU mutex poisoned".to_string())?;
        if guard.is_none() {
            *guard = init_gpu_context().ok();
        }
        let ctx = guard.as_ref().ok_or_else(|| "GLES 3.1 compute unavailable".to_string())?;
        unsafe {
            if (ctx.fns.egl_make_current)(ctx.display, ctx.surface, ctx.surface, ctx.context) == 0 {
                return Err("eglMakeCurrent failed".into());
            }
        }
        let _cur = CurrentGuard { ctx };
        f(ctx)
    }

    pub fn probe_info() -> GpuTelemetry {
        match with_gpu_context(|ctx| {
            Ok(GpuTelemetry {
                gpu_active: true,
                gpu_renderer: ctx.renderer.clone(),
                gpu_vendor: ctx.vendor.clone(),
                gpu_version: ctx.version.clone(),
                gpu_elapsed_ms: 0.0,
                gpu_workgroups: 0,
                max_compute_invocations: ctx.max_invocations,
                gpu_heatmap: vec![0u8; 64],
            })
        }) {
            Ok(t) => t,
            Err(_) => cpu_fallback_telemetry(&[], "Software/Unavailable", false),
        }
    }

    pub fn dispatch_records(records: &[GpuFileRecord]) -> GpuTelemetry {
        match with_gpu_context(|ctx| {
            let start = Instant::now();
            let count = records.len();
            if count == 0 {
                return Ok(GpuTelemetry {
                    gpu_active: true,
                    gpu_renderer: ctx.renderer.clone(),
                    gpu_vendor: ctx.vendor.clone(),
                    gpu_version: ctx.version.clone(),
                    gpu_elapsed_ms: start.elapsed().as_secs_f64() * 1000.0,
                    gpu_workgroups: 0,
                    max_compute_invocations: ctx.max_invocations,
                    gpu_heatmap: vec![0u8; 64],
                });
            }

            let in_bytes = (count * std::mem::size_of::<GpuFileRecord>()) as isize;
            let out_elems = count + 64;
            let out_bytes = (out_elems * std::mem::size_of::<u32>()) as isize;
            let zero_out = vec![0u32; out_elems];
            let groups = ((count as u32) + 63) / 64;

            let mut bins = [0u32; 64];
            unsafe {
                (ctx.fns.gl_bind_buffer)(GL_SHADER_STORAGE_BUFFER, ctx.ssbo_in);
                (ctx.fns.gl_buffer_data)(
                    GL_SHADER_STORAGE_BUFFER,
                    in_bytes,
                    records.as_ptr() as *const c_void,
                    GL_DYNAMIC_DRAW,
                );

                (ctx.fns.gl_bind_buffer)(GL_SHADER_STORAGE_BUFFER, ctx.ssbo_out);
                (ctx.fns.gl_buffer_data)(
                    GL_SHADER_STORAGE_BUFFER,
                    out_bytes,
                    zero_out.as_ptr() as *const c_void,
                    GL_DYNAMIC_DRAW,
                );

                (ctx.fns.gl_use_program)(ctx.program);
                if ctx.u_count_loc >= 0 {
                    (ctx.fns.gl_uniform1ui)(ctx.u_count_loc, count as c_uint);
                }
                (ctx.fns.gl_bind_buffer_base)(GL_SHADER_STORAGE_BUFFER, 0, ctx.ssbo_in);
                (ctx.fns.gl_bind_buffer_base)(GL_SHADER_STORAGE_BUFFER, 1, ctx.ssbo_out);

                (ctx.fns.gl_dispatch_compute)(groups, 1, 1);
                (ctx.fns.gl_memory_barrier)(GL_SHADER_STORAGE_BARRIER_BIT);

                (ctx.fns.gl_bind_buffer)(GL_SHADER_STORAGE_BUFFER, ctx.ssbo_out);
                let map_offset = (count * std::mem::size_of::<u32>()) as isize;
                let map_size = (64 * std::mem::size_of::<u32>()) as isize;
                let ptr = (ctx.fns.gl_map_buffer_range)(
                    GL_SHADER_STORAGE_BUFFER,
                    map_offset,
                    map_size,
                    GL_MAP_READ_BIT,
                );
                if !ptr.is_null() {
                    std::ptr::copy_nonoverlapping(ptr as *const u32, bins.as_mut_ptr(), 64);
                    let _ = (ctx.fns.gl_unmap_buffer)(GL_SHADER_STORAGE_BUFFER);
                }
            }

            let elapsed_ms = start.elapsed().as_secs_f64() * 1000.0;
            Ok(GpuTelemetry {
                gpu_active: true,
                gpu_renderer: ctx.renderer.clone(),
                gpu_vendor: ctx.vendor.clone(),
                gpu_version: ctx.version.clone(),
                gpu_elapsed_ms: elapsed_ms,
                gpu_workgroups: groups,
                max_compute_invocations: ctx.max_invocations,
                gpu_heatmap: normalize_heatmap(&bins),
            })
        }) {
            Ok(t) => t,
            Err(err) => {
                let mut fb = cpu_fallback_telemetry(records, &err, false);
                fb.gpu_vendor = err;
                fb
            }
        }
    }
}

#[cfg(not(target_os = "android"))]
mod android_gpu {
    use super::{cpu_fallback_telemetry, GpuFileRecord, GpuTelemetry};

    pub fn probe_info() -> GpuTelemetry {
        cpu_fallback_telemetry(&[], "Host Test CPU Sim", false)
    }

    pub fn dispatch_records(records: &[GpuFileRecord]) -> GpuTelemetry {
        cpu_fallback_telemetry(records, "Host Test CPU Sim", false)
    }
}

pub fn probe_gpu() -> GpuTelemetry {
    android_gpu::probe_info()
}

pub fn dispatch_file_analytics(files: &[FileEntry], dup_paths: &HashSet<&str>) -> GpuTelemetry {
    let records = build_gpu_records(files, dup_paths);
    android_gpu::dispatch_records(&records)
}
