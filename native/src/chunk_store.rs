use lz4_flex::{compress_prepend_size, decompress_size_prepended};
use parking_lot::RwLock;
use rustc_hash::FxHashMap;
use std::sync::atomic::{AtomicU64, Ordering};

use std::collections::VecDeque;

const MAX_ENTRIES: usize = 4096;

pub struct OffHeapChunkStore {
    store: RwLock<(FxHashMap<i64, Vec<u8>>, VecDeque<i64>)>,
    pub raw_bytes: AtomicU64,
    pub compressed_bytes: AtomicU64,
    pub puts: AtomicU64,
    pub gets: AtomicU64,
}

impl OffHeapChunkStore {
    pub fn new() -> Self {
        Self {
            store: RwLock::new((FxHashMap::default(), VecDeque::new())),
            raw_bytes: AtomicU64::new(0),
            compressed_bytes: AtomicU64::new(0),
            puts: AtomicU64::new(0),
            gets: AtomicU64::new(0),
        }
    }

    pub fn put(&self, key: i64, raw: &[u8]) -> usize {
        let compressed = compress_prepend_size(raw);
        let comp_len = compressed.len();
        let mut guard = self.store.write();
        let (ref mut map, ref mut order) = *guard;
        if let Some(prev) = map.insert(key, compressed) {
            self.compressed_bytes.fetch_sub(prev.len() as u64, Ordering::Relaxed);
        } else {
            order.push_back(key);
            while map.len() > MAX_ENTRIES {
                if let Some(old_k) = order.pop_front() {
                    if let Some(old_v) = map.remove(&old_k) {
                        self.compressed_bytes.fetch_sub(old_v.len() as u64, Ordering::Relaxed);
                    }
                } else {
                    break;
                }
            }
        }
        self.raw_bytes.fetch_add(raw.len() as u64, Ordering::Relaxed);
        self.compressed_bytes.fetch_add(comp_len as u64, Ordering::Relaxed);
        self.puts.fetch_add(1, Ordering::Relaxed);
        comp_len
    }

    pub fn get(&self, key: i64) -> Option<Vec<u8>> {
        self.gets.fetch_add(1, Ordering::Relaxed);
        let guard = self.store.read();
        let compressed = guard.0.get(&key)?;
        decompress_size_prepended(compressed).ok()
    }

    pub fn remove(&self, key: i64) -> bool {
        let mut guard = self.store.write();
        if let Some(prev) = guard.0.remove(&key) {
            self.compressed_bytes.fetch_sub(prev.len() as u64, Ordering::Relaxed);
            true
        } else {
            false
        }
    }

    pub fn entry_count(&self) -> usize {
        self.store.read().0.len()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn roundtrip_compresses_chunk_data() {
        let s = OffHeapChunkStore::new();
        let mut raw = vec![0u8; 32768];
        for i in (0..raw.len()).step_by(64) {
            raw[i] = (i & 0xFF) as u8;
        }
        let clen = s.put(42, &raw);
        assert!(clen < raw.len() / 4);
        assert_eq!(s.get(42).unwrap(), raw);
        assert!(s.remove(42));
        assert_eq!(s.entry_count(), 0);
    }
}
