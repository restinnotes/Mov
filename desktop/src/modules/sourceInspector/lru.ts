// 有界 LRU：Source Inspector 只缓存 source info + 每 BVID 第一页评论。
// 上限 3~5 个 BVID，淘汰最久未用；分页后续页、楼中楼数据永不进此缓存。

export class LruCache<K, V> {
  private readonly maxSize: number
  private readonly entries = new Map<K, V>()

  constructor(maxSize = 5) {
    this.maxSize = Math.max(1, Math.floor(maxSize))
  }

  get size(): number {
    return this.entries.size
  }

  has(key: K): boolean {
    return this.entries.has(key)
  }

  get(key: K): V | undefined {
    const value = this.entries.get(key)
    if (value === undefined) return undefined
    // 刷新 recency
    this.entries.delete(key)
    this.entries.set(key, value)
    return value
  }

  peek(key: K): V | undefined {
    return this.entries.get(key)
  }

  set(key: K, value: V): void {
    this.entries.delete(key)
    this.entries.set(key, value)
    while (this.entries.size > this.maxSize) {
      const oldest = this.entries.keys().next()
      if (oldest.done) break
      this.entries.delete(oldest.value)
    }
  }

  delete(key: K): boolean {
    return this.entries.delete(key)
  }

  clear(): void {
    this.entries.clear()
  }

  keys(): K[] {
    return [...this.entries.keys()]
  }
}
