use rayon::prelude::*;
use std::cmp::Ordering as CmpOrdering;
use std::collections::BinaryHeap;
use std::sync::atomic::{AtomicU64, Ordering};

pub const CELL_OPEN: u8 = 0;
pub const CELL_BLOCKED: u8 = 1;
pub const CELL_HAZARD: u8 = 2;

#[derive(Copy, Clone, Eq, PartialEq)]
struct Node {
    f: i32,
    g: i32,
    idx: u32,
}

impl Ord for Node {
    fn cmp(&self, other: &Self) -> CmpOrdering {
        other.f.cmp(&self.f).then_with(|| other.g.cmp(&self.g))
    }
}

impl PartialOrd for Node {
    fn partial_cmp(&self, other: &Self) -> Option<CmpOrdering> {
        Some(self.cmp(other))
    }
}

pub static PATHS_SOLVED: AtomicU64 = AtomicU64::new(0);

#[inline(always)]
fn heuristic(x: i32, y: i32, z: i32, gx: i32, gy: i32, gz: i32) -> i32 {
    let dx = (x - gx).abs();
    let dy = (y - gy).abs();
    let dz = (z - gz).abs();
    (dx + dz) * 10 + dy * 14
}

pub fn solve_astar_3d(
    grid: &[u8],
    size_x: usize,
    size_y: usize,
    size_z: usize,
    start: (i32, i32, i32),
    goal: (i32, i32, i32),
    max_expansions: usize,
) -> Vec<(i32, i32, i32)> {
    let total = size_x * size_y * size_z;
    if total == 0 || grid.len() < total {
        return Vec::new();
    }
    let to_idx = |x: i32, y: i32, z: i32| -> Option<usize> {
        if x < 0 || y < 0 || z < 0 {
            return None;
        }
        let (ux, uy, uz) = (x as usize, y as usize, z as usize);
        if ux >= size_x || uy >= size_y || uz >= size_z {
            return None;
        }
        Some((uy * size_z + uz) * size_x + ux)
    };

    let Some(start_idx) = to_idx(start.0, start.1, start.2) else {
        return Vec::new();
    };
    let Some(goal_idx) = to_idx(goal.0, goal.1, goal.2) else {
        return Vec::new();
    };

    let mut g_score = vec![i32::MAX; total];
    let mut came_from = vec![u32::MAX; total];
    let mut heap = BinaryHeap::with_capacity(256);

    g_score[start_idx] = 0;
    heap.push(Node {
        f: heuristic(start.0, start.1, start.2, goal.0, goal.1, goal.2),
        g: 0,
        idx: start_idx as u32,
    });

    let mut best_idx = start_idx;
    let mut best_h = heuristic(start.0, start.1, start.2, goal.0, goal.1, goal.2);
    let mut expansions = 0usize;

    const DIRS: [(i32, i32, i32, i32); 12] = [
        (1, 0, 0, 10),
        (-1, 0, 0, 10),
        (0, 0, 1, 10),
        (0, 0, -1, 10),
        (1, 1, 0, 14),
        (-1, 1, 0, 14),
        (0, 1, 1, 14),
        (0, 1, -1, 14),
        (1, -1, 0, 12),
        (-1, -1, 0, 12),
        (0, -1, 1, 12),
        (0, -1, -1, 12),
    ];

    while let Some(cur) = heap.pop() {
        let idx = cur.idx as usize;
        if idx == goal_idx {
            best_idx = idx;
            break;
        }
        if cur.g > g_score[idx] {
            continue;
        }
        expansions += 1;
        if expansions >= max_expansions {
            break;
        }

        let x = (idx % size_x) as i32;
        let z = ((idx / size_x) % size_z) as i32;
        let y = (idx / (size_x * size_z)) as i32;

        for &(dx, dy, dz, step_cost) in &DIRS {
            let nx = x + dx;
            let ny = y + dy;
            let nz = z + dz;
            let Some(nidx) = to_idx(nx, ny, nz) else {
                continue;
            };
            let cell = grid[nidx];
            if cell == CELL_BLOCKED {
                continue;
            }
            let extra = if cell == CELL_HAZARD { 40 } else { 0 };
            let ng = cur.g + step_cost + extra;
            if ng < g_score[nidx] {
                g_score[nidx] = ng;
                came_from[nidx] = idx as u32;
                let h = heuristic(nx, ny, nz, goal.0, goal.1, goal.2);
                if h < best_h {
                    best_h = h;
                    best_idx = nidx;
                }
                heap.push(Node {
                    f: ng + h,
                    g: ng,
                    idx: nidx as u32,
                });
            }
        }
    }

    PATHS_SOLVED.fetch_add(1, Ordering::Relaxed);

    let mut path = Vec::new();
    let mut cur = best_idx;
    while cur != u32::MAX as usize && cur < total {
        let x = (cur % size_x) as i32;
        let z = ((cur / size_x) % size_z) as i32;
        let y = (cur / (size_x * size_z)) as i32;
        path.push((x, y, z));
        if cur == start_idx {
            break;
        }
        cur = came_from[cur] as usize;
    }
    path.reverse();
    path
}

pub fn solve_batch_parallel(
    grids: &[&[u8]],
    dims: &[(usize, usize, usize)],
    starts: &[(i32, i32, i32)],
    goals: &[(i32, i32, i32)],
    max_expansions: usize,
) -> Vec<Vec<(i32, i32, i32)>> {
    (0..grids.len())
        .into_par_iter()
        .map(|i| solve_astar_3d(grids[i], dims[i].0, dims[i].1, dims[i].2, starts[i], goals[i], max_expansions))
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn astar_routes_around_wall() {
        let (sx, sy, sz) = (8, 3, 8);
        let mut grid = vec![CELL_OPEN; sx * sy * sz];
        for z in 0..7 {
            grid[(1 * sz + z) * sx + 4] = CELL_BLOCKED;
        }
        let path = solve_astar_3d(&grid, sx, sy, sz, (1, 1, 1), (6, 1, 1), 2048);
        assert_eq!(path.first().copied(), Some((1, 1, 1)));
        assert_eq!(path.last().copied(), Some((6, 1, 1)));
        assert!(path.len() > 5);
    }
}
