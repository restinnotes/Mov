use std::ptr;
use std::sync::atomic::{AtomicUsize, Ordering};

/// 缓存行对齐的原子游标，避免生产者（解码线程）与消费者（声卡实时回调线程）
/// 在同一 64 字节缓存行上发生伪共享（false sharing）
#[repr(align(64))]
struct CacheAlignedUsize(AtomicUsize);

impl CacheAlignedUsize {
    fn new(value: usize) -> Self {
        Self(AtomicUsize::new(value))
    }

    #[inline]
    fn load(&self, ordering: Ordering) -> usize {
        self.0.load(ordering)
    }

    #[inline]
    fn store(&self, value: usize, ordering: Ordering) {
        self.0.store(value, ordering);
    }
}

/// 单生产者、单消费者 PCM 环形缓冲
///
/// 设备回调只执行固定次数的原子读写和连续内存块复制，不分配内存、不加锁。
/// 容量向上取 2 的幂以便用位掩码替代取模，读写游标按 64 字节缓存行隔离。
pub struct PcmRing {
    samples: *mut f32,
    capacity: usize,
    mask: usize,
    read_position: CacheAlignedUsize,
    write_position: CacheAlignedUsize,
}

// 每个槽位只会由生产者写入、消费者读取，位置发布使用 Release/Acquire 配对
unsafe impl Send for PcmRing {}
unsafe impl Sync for PcmRing {}

impl Drop for PcmRing {
    fn drop(&mut self) {
        // SAFETY: samples 来自 Vec::into_boxed_slice -> Box::into_raw，长度恰好为 capacity
        unsafe {
            let slice = ptr::slice_from_raw_parts_mut(self.samples, self.capacity);
            drop(Box::from_raw(slice));
        }
    }
}

impl PcmRing {
    pub fn new(capacity_samples: usize) -> Self {
        let capacity = capacity_samples
            .max(2)
            .checked_next_power_of_two()
            .unwrap_or(1usize << (usize::BITS - 1));
        let boxed = vec![0.0f32; capacity].into_boxed_slice();
        let samples = Box::into_raw(boxed) as *mut f32;
        Self {
            samples,
            capacity,
            mask: capacity - 1,
            read_position: CacheAlignedUsize::new(0),
            write_position: CacheAlignedUsize::new(0),
        }
    }

    #[inline]
    pub fn capacity(&self) -> usize {
        self.capacity
    }

    #[inline]
    pub fn readable_samples(&self) -> usize {
        let read = self.read_position.load(Ordering::Acquire);
        let write = self.write_position.load(Ordering::Acquire);
        write.wrapping_sub(read).min(self.capacity)
    }

    #[inline]
    pub fn writable_samples(&self) -> usize {
        self.capacity.saturating_sub(self.readable_samples())
    }

    /// 批量写入样本，返回实际写入的样本数（单次 Acquire + 最多两次连续 memcpy + 单次 Release）
    pub fn try_push_samples(&self, src: &[f32]) -> usize {
        if src.is_empty() {
            return 0;
        }
        let write = self.write_position.load(Ordering::Relaxed);
        let read = self.read_position.load(Ordering::Acquire);
        let free = self.capacity.saturating_sub(write.wrapping_sub(read));
        let to_write = src.len().min(free);
        if to_write == 0 {
            return 0;
        }

        let start = write & self.mask;
        let first = to_write.min(self.capacity - start);
        // SAFETY: SPSC 模型下生产者独占尚未发布的 [write, write + to_write) 区间
        unsafe {
            ptr::copy_nonoverlapping(src.as_ptr(), self.samples.add(start), first);
            let remaining = to_write - first;
            if remaining > 0 {
                ptr::copy_nonoverlapping(src.as_ptr().add(first), self.samples, remaining);
            }
        }
        self.write_position
            .store(write.wrapping_add(to_write), Ordering::Release);
        to_write
    }

    /// 批量读取样本，返回实际读取的样本数（单次 Acquire + 最多两次连续 memcpy + 单次 Release）
    pub fn pop_samples(&self, dst: &mut [f32]) -> usize {
        if dst.is_empty() {
            return 0;
        }
        let read = self.read_position.load(Ordering::Relaxed);
        let write = self.write_position.load(Ordering::Acquire);
        let available = write.wrapping_sub(read).min(self.capacity);
        let to_read = dst.len().min(available);
        if to_read == 0 {
            return 0;
        }

        let start = read & self.mask;
        let first = to_read.min(self.capacity - start);
        // SAFETY: 槽位已由生产者 Release 发布，消费者在推进 read_position 前独占读取
        unsafe {
            ptr::copy_nonoverlapping(self.samples.add(start), dst.as_mut_ptr(), first);
            let remaining = to_read - first;
            if remaining > 0 {
                ptr::copy_nonoverlapping(self.samples, dst.as_mut_ptr().add(first), remaining);
            }
        }
        self.read_position
            .store(read.wrapping_add(to_read), Ordering::Release);
        to_read
    }

    pub fn try_push_frame(&self, frame: &[f32]) -> bool {
        if frame.is_empty() || frame.len() > self.capacity {
            return false;
        }
        let write = self.write_position.load(Ordering::Relaxed);
        let read = self.read_position.load(Ordering::Acquire);
        if write.wrapping_sub(read) > self.capacity.saturating_sub(frame.len()) {
            return false;
        }

        let start = write & self.mask;
        let first = frame.len().min(self.capacity - start);
        unsafe {
            ptr::copy_nonoverlapping(frame.as_ptr(), self.samples.add(start), first);
            let remaining = frame.len() - first;
            if remaining > 0 {
                ptr::copy_nonoverlapping(frame.as_ptr().add(first), self.samples, remaining);
            }
        }
        self.write_position
            .store(write.wrapping_add(frame.len()), Ordering::Release);
        true
    }

    pub fn try_pop_frame(&self, frame: &mut [f32]) -> bool {
        if frame.is_empty() || frame.len() > self.capacity {
            return false;
        }
        let read = self.read_position.load(Ordering::Relaxed);
        let write = self.write_position.load(Ordering::Acquire);
        if write.wrapping_sub(read) < frame.len() {
            return false;
        }

        let start = read & self.mask;
        let first = frame.len().min(self.capacity - start);
        unsafe {
            ptr::copy_nonoverlapping(self.samples.add(start), frame.as_mut_ptr(), first);
            let remaining = frame.len() - first;
            if remaining > 0 {
                ptr::copy_nonoverlapping(self.samples, frame.as_mut_ptr().add(first), remaining);
            }
        }
        self.read_position
            .store(read.wrapping_add(frame.len()), Ordering::Release);
        true
    }
}

#[cfg(test)]
mod tests {
    use super::PcmRing;
    use std::sync::Arc;
    use std::thread;

    #[test]
    fn frames_are_published_and_consumed_atomically() {
        let ring = PcmRing::new(4);
        assert!(ring.try_push_frame(&[1.0, 2.0]));
        assert!(ring.try_push_frame(&[3.0, 4.0]));
        assert!(!ring.try_push_frame(&[5.0, 6.0]));

        let mut frame = [0.0; 2];
        assert!(ring.try_pop_frame(&mut frame));
        assert_eq!(frame, [1.0, 2.0]);
        assert!(ring.try_pop_frame(&mut frame));
        assert_eq!(frame, [3.0, 4.0]);
        assert!(!ring.try_pop_frame(&mut frame));
    }

    #[test]
    fn wrapped_positions_preserve_sample_order() {
        let ring = PcmRing::new(6);
        let mut frame = [0.0; 2];
        for index in 0..100 {
            let expected = [index as f32, index as f32 + 0.5];
            assert!(ring.try_push_frame(&expected));
            assert!(ring.try_pop_frame(&mut frame));
            assert_eq!(frame, expected);
        }
    }

    #[test]
    fn producer_and_consumer_can_run_without_locks() {
        let ring = Arc::new(PcmRing::new(256));
        let producer_ring = Arc::clone(&ring);
        let producer = thread::spawn(move || {
            for index in 0..10_000u32 {
                let frame = [index as f32, -(index as f32)];
                while !producer_ring.try_push_frame(&frame) {
                    thread::yield_now();
                }
            }
        });

        let mut frame = [0.0; 2];
        for index in 0..10_000u32 {
            while !ring.try_pop_frame(&mut frame) {
                thread::yield_now();
            }
            assert_eq!(frame, [index as f32, -(index as f32)]);
        }
        assert!(producer.join().is_ok());
    }

    #[test]
    fn bulk_push_and_pop_preserve_order_across_wrap_boundary() {
        let ring = PcmRing::new(16);
        assert_eq!(ring.capacity(), 16);

        let first: Vec<f32> = (0..12).map(|v| v as f32).collect();
        assert_eq!(ring.try_push_samples(&first), 12);
        let mut out = vec![0.0; 10];
        assert_eq!(ring.pop_samples(&mut out), 10);
        assert_eq!(out, first[..10]);

        // 此次写入跨越环形缓冲尾部并回绕到开头
        let second: Vec<f32> = (12..26).map(|v| v as f32).collect();
        assert_eq!(ring.try_push_samples(&second), 14);
        assert_eq!(ring.readable_samples(), 16);

        let mut all = vec![0.0; 16];
        assert_eq!(ring.pop_samples(&mut all), 16);
        let expected: Vec<f32> = (10..26).map(|v| v as f32).collect();
        assert_eq!(all, expected);
    }
}
