# Mov 静态资料协议 v1

客户端的基址是含 `v1/` 的目录。所有索引均是 UTF-8，没有 BOM；ID 是不透明且区分大小写的字符串。来源是资料，**不是 PlayableSource**。不把历史资料当播放源，不把用户名当演奏者。

## 基本约定

- `v1/manifest.json`: `schema:1`，`normalization:"mov1"`，`revision`，`counts`，`sources`，`files`。`files[path]` 包含压缩字节数 `bytes`、压缩字节 `sha256`、原文 `plain_sha256`。路径从 `v1/` 算起。revision 为整张文件表按键排序、无空白、非 ASCII 不转义的 UTF-8 JSON 的 SHA-256。哈希用于文件一致性，不代替 HTTPS/授权。gzip mtime=0，不保留原始文件名。
- `mov1`：NFKD → locale 无关 lowercase → 只保留 Unicode Letter/Number → 逐 Unicode 码点应用 [固定简繁表](data/fold.json)。不对命名本身做猜测；“阿格丽希/阿格里奇”等异译由别名处理。保留重复和冲突的人名键，不返回虚假的“唯一命中”。[Python/Kotlin/浏览器用同一组向量](data/protocol-vectors.json)。
- 分桶：SHA-1(key 的 UTF-8)，首字节 `b`；`work` 桶用 `b & 63`，其余用 `b`，两位小写十六进制。人/作品的 key 是原样的 ID，别名的 key 是已规范化的全文。SHA-1 只做散列分桶，不用于安全验证。
- `core/composers.json.gz` 是 APK 小字典。热/冷作曲家全体另有 `shards/composer/{00..ff}`；冷库不会被挤进 APK。JSON map 的 key 是 ID。每行 `{id,name,aliases[],birth?,death?,period?,provenance[]}`。空期/未知年不是 0，不应补写。
- `core/bloom.bin.gz` 解压后 12 字节头：ASCII `MVB1`、4 字节大端无符号 bitCount、4 字节大端无符号 k。SHA-1 头两个大端无符号 32 位字为 a、b；`probe[i]=(a+i*(b|1))%bitCount`，中间使用 64 位、**不作 32 位溢出**，i 从 0 到 k-1。字节中 bit 0 是低位。Bloom 纳入全部规范化别名及复合编号键；命中仍须读 alias 文件。拒绝已知键是构建错误。
- `shards/alias/{00..ff}.json.gz`: `{normalKey:[{kind,id},…]}`，kind 为 `composer|performer|work`。同一人可有多个不同 kind。作品标号查询另生成 `normalize(composer_id+"|"+catalog)`。仅输入“第五交响曲”不能确认唯一作品，即使碰巧只取到一个候选。
- `shards/performer/{00..ff}.json.gz`: `{id: {id,name,aliases,roles[],birth?,death?,credit_only?,provenance[]}}`。角色例 `PIANIST/VIOLINIST/CONDUCTOR/ORCHESTRA/ENSEMBLE/PERFORMER`。孤立 artist-credit 的 `credit_only:true` 行只作候选，不得仅据此认出演奏者。
- `shards/work/{00..3f}.json.gz`: `{id:{id,name,composer_id?,catalog?,catalogs?,aliases[],period?,genre?,parent_work_id?,parts?,provenance[]}}`。父作品和乐章保留独立身份；多位或缺失作曲家，不强行指定唯一 id。
- `shards/recording/{00..ff}.json.gz`: 分片键为 work_id，`{work_id:[{id,name,work_id,performer_ids[],orchestra_id?,year?,date_begin?,date_end?,source_ids?,reference_codes?,artist_credits?,provenance[]}]}`。year 只指有根据的录音年；可有日期范围，无日期就留空。MB 同一 recording ID 能经不同发行出现，一首作品、演奏者或年份相同都不足以断定同演出。艺人署名不是 performer_ids。引用公共来源平台 ID 用于核对同一资料，**不表示有权播放**。
- 以上最后五个目录的所有桶都存在，空桶的 JSON 为 `{}`。对 id 的引用不能拿它的显示名散列。新可选字段允许忽略；重定义散列、基础折叠或桶布局需新 schema 版本。

## 大小、时延、缓存

发布方报告实际压缩字节而不是固定承诺（含 gzip 开销）。L0 紧凑并只缓存确定性否定门禁；所有别名不丢。语料无限增长时，固定 <1MB Bloom 不可能同时永久保证给定误判率，故用可测门槛阻止误发布，而不是丢条目。固定 64/256 桶也不可能保证每桶永远小于 15 KiB。客户端以 manifest 字节数在下载前判断自身资源预算，超限或传输失败保持未知、不缓存错误。若未来 p95 过大，可在新版 manifest 加二级目录/更多哈希位并升级客户端；不要原地改变 v1 的路由。

维护端、网页与 Android 各自计时；桌面 SQLite、Python 或浏览器热读不是 Android 真机 <2ms 证明。持久缓存应以 (base,revision,path) 命名、完成完整性检查后再提交；不可在离线时把未运行过的冷库当作已缓存。一个名字冷查可能需要一份别名和一份实体分片，不承诺所有查询恰好一请求。
