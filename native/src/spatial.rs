use parking_lot::RwLock;
use rustc_hash::FxHashMap;
use std::sync::atomic::{AtomicU64, Ordering};

const CELL_SHIFT: i32 = 4;

#[inline(always)]
fn pack_cell(cx: i32, cy: i32, cz: i32) -> i64 {
    ((cx as i64 & 0x3FFFFF) << 42) | ((cz as i64 & 0x3FFFFF) << 20) | (cy as i64 & 0xFFFFF)
}

#[derive(Default)]
pub struct DimensionSpatialGrid {
    ids: Vec<i32>,
    flags: Vec<u32>,
    min_x: Vec<f64>,
    min_y: Vec<f64>,
    min_z: Vec<f64>,
    max_x: Vec<f64>,
    max_y: Vec<f64>,
    max_z: Vec<f64>,
    cells: FxHashMap<i64, Vec<u32>>,
}

impl DimensionSpatialGrid {
    pub fn rebuild(
        &mut self,
        ids: &[i32],
        flags: &[u32],
        bounds: &[f64],
    ) {
        let n = ids.len();
        self.ids.clear();
        self.flags.clear();
        self.min_x.clear();
        self.min_y.clear();
        self.min_z.clear();
        self.max_x.clear();
        self.max_y.clear();
        self.max_z.clear();
        for v in self.cells.values_mut() {
            v.clear();
        }

        self.ids.reserve(n);
        self.flags.reserve(n);
        self.min_x.reserve(n);
        self.min_y.reserve(n);
        self.min_z.reserve(n);
        self.max_x.reserve(n);
        self.max_y.reserve(n);
        self.max_z.reserve(n);

        for i in 0..n {
            let b = i * 6;
            let x0 = bounds[b];
            let y0 = bounds[b + 1];
            let z0 = bounds[b + 2];
            let x1 = bounds[b + 3];
            let y1 = bounds[b + 4];
            let z1 = bounds[b + 5];

            let idx = i as u32;
            self.ids.push(ids[i]);
            self.flags.push(flags[i]);
            self.min_x.push(x0);
            self.min_y.push(y0);
            self.min_z.push(z0);
            self.max_x.push(x1);
            self.max_y.push(y1);
            self.max_z.push(z1);

            let cx0 = (x0.floor() as i32) >> CELL_SHIFT;
            let cy0 = (y0.floor() as i32) >> CELL_SHIFT;
            let cz0 = (z0.floor() as i32) >> CELL_SHIFT;
            let cx1 = (x1.floor() as i32) >> CELL_SHIFT;
            let cy1 = (y1.floor() as i32) >> CELL_SHIFT;
            let cz1 = (z1.floor() as i32) >> CELL_SHIFT;

            for cx in cx0..=cx1 {
                for cz in cz0..=cz1 {
                    for cy in cy0..=cy1 {
                        self.cells.entry(pack_cell(cx, cy, cz)).or_default().push(idx);
                    }
                }
            }
        }
    }

    pub fn query_aabb(
        &self,
        qx0: f64,
        qy0: f64,
        qz0: f64,
        qx1: f64,
        qy1: f64,
        qz1: f64,
        required_mask: u32,
        exclude_id: i32,
        out: &mut [i32],
    ) -> usize {
        let cx0 = (qx0.floor() as i32) >> CELL_SHIFT;
        let cy0 = (qy0.floor() as i32) >> CELL_SHIFT;
        let cz0 = (qz0.floor() as i32) >> CELL_SHIFT;
        let cx1 = (qx1.floor() as i32) >> CELL_SHIFT;
        let cy1 = (qy1.floor() as i32) >> CELL_SHIFT;
        let cz1 = (qz1.floor() as i32) >> CELL_SHIFT;

        let single_cell = cx0 == cx1 && cy0 == cy1 && cz0 == cz1;
        let mut written = 0usize;
        let cap = out.len();

        for cx in cx0..=cx1 {
            for cz in cz0..=cz1 {
                for cy in cy0..=cy1 {
                    let Some(bucket) = self.cells.get(&pack_cell(cx, cy, cz)) else {
                        continue;
                    };
                    for &raw_idx in bucket {
                        let i = raw_idx as usize;
                        if (self.flags[i] & required_mask) != required_mask {
                            continue;
                        }
                        let eid = self.ids[i];
                        if eid == exclude_id {
                            continue;
                        }
                        if self.max_x[i] <= qx0
                            || self.min_x[i] >= qx1
                            || self.max_y[i] <= qy0
                            || self.min_y[i] >= qy1
                            || self.max_z[i] <= qz0
                            || self.min_z[i] >= qz1
                        {
                            continue;
                        }
                        if !single_cell && out[..written].contains(&eid) {
                            continue;
                        }
                        if written < cap {
                            out[written] = eid;
                            written += 1;
                        } else {
                            return written;
                        }
                    }
                }
            }
        }
        written
    }
}

pub struct SpatialManager {
    dims: RwLock<FxHashMap<i32, DimensionSpatialGrid>>,
    pub queries: AtomicU64,
    pub rebuilds: AtomicU64,
}

impl SpatialManager {
    pub fn new() -> Self {
        Self {
            dims: RwLock::new(FxHashMap::default()),
            queries: AtomicU64::new(0),
            rebuilds: AtomicU64::new(0),
        }
    }

    pub fn rebuild_dim(&self, dim_id: i32, ids: &[i32], flags: &[u32], bounds: &[f64]) {
        let mut map = self.dims.write();
        map.entry(dim_id).or_default().rebuild(ids, flags, bounds);
        self.rebuilds.fetch_add(1, Ordering::Relaxed);
    }

    pub fn query_dim(
        &self,
        dim_id: i32,
        qx0: f64,
        qy0: f64,
        qz0: f64,
        qx1: f64,
        qy1: f64,
        qz1: f64,
        required_mask: u32,
        exclude_id: i32,
        out: &mut [i32],
    ) -> usize {
        self.queries.fetch_add(1, Ordering::Relaxed);
        let map = self.dims.read();
        match map.get(&dim_id) {
            Some(g) => g.query_aabb(qx0, qy0, qz0, qx1, qy1, qz1, required_mask, exclude_id, out),
            None => 0,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn spatial_grid_finds_overlapping_entities_without_duplicates() {
        let mgr = SpatialManager::new();
        let ids = [10, 20, 30];
        let flags = [0b11, 0b01, 0b11];
        let bounds = [
            15.5, 64.0, 15.5, 16.5, 66.0, 16.5,
            100.0, 64.0, 100.0, 101.0, 66.0, 101.0,
            14.0, 64.0, 14.0, 15.0, 66.0, 15.0,
        ];
        mgr.rebuild_dim(0, &ids, &flags, &bounds);
        let mut out = [0i32; 16];
        let n = mgr.query_dim(0, 13.0, 63.0, 13.0, 17.0, 67.0, 17.0, 0b10, -1, &mut out);
        assert_eq!(n, 2);
        let mut got = out[..n].to_vec();
        got.sort();
        assert_eq!(got, vec![10, 30]);
    }
}
