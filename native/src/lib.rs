pub mod chunk_store;
pub mod pathfind;
pub mod spatial;

use chunk_store::OffHeapChunkStore;
use jni::objects::{JByteArray, JClass, JDoubleArray, JIntArray};
use jni::sys::{jboolean, jdouble, jint, jlong, jlongArray, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use once_cell::sync::Lazy;
use spatial::SpatialManager;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::atomic::Ordering;

static SPATIAL: Lazy<SpatialManager> = Lazy::new(SpatialManager::new);
static CHUNKS: Lazy<OffHeapChunkStore> = Lazy::new(OffHeapChunkStore::new);

#[no_mangle]
pub extern "system" fn Java_dev_chelokot_turboforge_NativeBridge_nativeVersion(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    1
}

#[no_mangle]
pub extern "system" fn Java_dev_chelokot_turboforge_NativeBridge_spatialRebuild(
    env: JNIEnv,
    _class: JClass,
    dim_id: jint,
    ids: JIntArray,
    flags: JIntArray,
    bounds: JDoubleArray,
) -> jboolean {
    let res = catch_unwind(AssertUnwindSafe(|| -> Result<(), jni::errors::Error> {
        let n = env.get_array_length(&ids)? as usize;
        if n == 0 {
            SPATIAL.rebuild_dim(dim_id, &[], &[], &[]);
            return Ok(());
        }
        let mut id_buf = vec![0i32; n];
        let mut fl_buf = vec![0i32; n];
        let mut bd_buf = vec![0f64; n * 6];
        env.get_int_array_region(&ids, 0, &mut id_buf)?;
        env.get_int_array_region(&flags, 0, &mut fl_buf)?;
        env.get_double_array_region(&bounds, 0, &mut bd_buf)?;
        let fl_u32: Vec<u32> = fl_buf.into_iter().map(|v| v as u32).collect();
        SPATIAL.rebuild_dim(dim_id, &id_buf, &fl_u32, &bd_buf);
        Ok(())
    }));
    match res {
        Ok(Ok(())) => JNI_TRUE,
        _ => JNI_FALSE,
    }
}

#[no_mangle]
pub extern "system" fn Java_dev_chelokot_turboforge_NativeBridge_spatialQueryAabb(
    env: JNIEnv,
    _class: JClass,
    dim_id: jint,
    qx0: jdouble,
    qy0: jdouble,
    qz0: jdouble,
    qx1: jdouble,
    qy1: jdouble,
    qz1: jdouble,
    required_mask: jint,
    exclude_id: jint,
    out_ids: JIntArray,
) -> jint {
    let res = catch_unwind(AssertUnwindSafe(|| -> Result<jint, jni::errors::Error> {
        let cap = env.get_array_length(&out_ids)? as usize;
        let mut out = vec![0i32; cap];
        let written = SPATIAL.query_dim(
            dim_id,
            qx0,
            qy0,
            qz0,
            qx1,
            qy1,
            qz1,
            required_mask as u32,
            exclude_id,
            &mut out,
        );
        if written > 0 {
            env.set_int_array_region(&out_ids, 0, &out[..written])?;
        }
        Ok(written as jint)
    }));
    match res {
        Ok(Ok(n)) => n,
        _ => -1,
    }
}

#[no_mangle]
pub extern "system" fn Java_dev_chelokot_turboforge_NativeBridge_chunkPut(
    env: JNIEnv,
    _class: JClass,
    key: jlong,
    data: JByteArray,
) -> jint {
    let res = catch_unwind(AssertUnwindSafe(|| -> Result<jint, jni::errors::Error> {
        let raw = env.convert_byte_array(&data)?;
        Ok(CHUNKS.put(key, &raw) as jint)
    }));
    match res {
        Ok(Ok(n)) => n,
        _ => -1,
    }
}

#[no_mangle]
pub extern "system" fn Java_dev_chelokot_turboforge_NativeBridge_chunkGet(
    env: JNIEnv,
    _class: JClass,
    key: jlong,
) -> jni::sys::jbyteArray {
    let res = catch_unwind(AssertUnwindSafe(|| -> Option<jni::sys::jbyteArray> {
        let raw = CHUNKS.get(key)?;
        let arr = env.byte_array_from_slice(&raw).ok()?;
        Some(arr.into_raw())
    }));
    match res {
        Ok(Some(arr)) => arr,
        _ => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_dev_chelokot_turboforge_NativeBridge_chunkRemove(
    _env: JNIEnv,
    _class: JClass,
    key: jlong,
) -> jboolean {
    if CHUNKS.remove(key) { JNI_TRUE } else { JNI_FALSE }
}

#[no_mangle]
pub extern "system" fn Java_dev_chelokot_turboforge_NativeBridge_astarSolve(
    env: JNIEnv,
    _class: JClass,
    grid: JByteArray,
    sx: jint,
    sy: jint,
    sz: jint,
    start_x: jint,
    start_y: jint,
    start_z: jint,
    goal_x: jint,
    goal_y: jint,
    goal_z: jint,
    max_expansions: jint,
    out_xyz: JIntArray,
) -> jint {
    let res = catch_unwind(AssertUnwindSafe(|| -> Result<jint, jni::errors::Error> {
        let raw = env.convert_byte_array(&grid)?;
        let path = pathfind::solve_astar_3d(
            &raw,
            sx as usize,
            sy as usize,
            sz as usize,
            (start_x, start_y, start_z),
            (goal_x, goal_y, goal_z),
            max_expansions.max(32) as usize,
        );
        let cap = (env.get_array_length(&out_xyz)? as usize) / 3;
        let count = path.len().min(cap);
        let mut flat = Vec::with_capacity(count * 3);
        for &(x, y, z) in &path[..count] {
            flat.push(x);
            flat.push(y);
            flat.push(z);
        }
        if !flat.is_empty() {
            env.set_int_array_region(&out_xyz, 0, &flat)?;
        }
        Ok(count as jint)
    }));
    match res {
        Ok(Ok(n)) => n,
        _ => -1,
    }
}

#[no_mangle]
pub extern "system" fn Java_dev_chelokot_turboforge_NativeBridge_telemetry(
    env: JNIEnv,
    _class: JClass,
) -> jlongArray {
    let stats = [
        SPATIAL.rebuilds.load(Ordering::Relaxed) as jlong,
        SPATIAL.queries.load(Ordering::Relaxed) as jlong,
        pathfind::PATHS_SOLVED.load(Ordering::Relaxed) as jlong,
        CHUNKS.entry_count() as jlong,
        CHUNKS.compressed_bytes.load(Ordering::Relaxed) as jlong,
        CHUNKS.raw_bytes.load(Ordering::Relaxed) as jlong,
    ];
    match env.new_long_array(stats.len() as i32) {
        Ok(arr) => {
            let _ = env.set_long_array_region(&arr, 0, &stats);
            arr.into_raw()
        }
        Err(_) => std::ptr::null_mut(),
    }
}
