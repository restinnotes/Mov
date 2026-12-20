# 古典录音静态目录

给 Mov. 提供「这个名字可能是谁、这首作品有哪些历史录音记录」的离线字典。它不是曲库，不含可播放地址，不读取用户的收藏、播放记录或同步库。Android 端负责把这些资料与用户**实际能播放**的来源关联。

只用 Python 3.10+ 标准库。以下命令都在本目录运行：

```sh
python3 catalog.py build
python3 catalog.py verify --strict
python3 -m unittest discover -s tests -v
python3 -m http.server 8000 --directory build/site
```

打开 `http://localhost:8000`，搜“贝多芬 Op.111”、演奏者中文异译或外文全名。点作品可见具体录音参照；乐章录音按乐章列，不冒充整首录音。只有证据不足的署名时，界面明确显示“署名线索”。找不到与网络失败分别提示。

默认构建只包含**启动词表和三个有出处的录音参照**，不是完整历史录音史。测试“CF#001”可追溯到[现场记录目录](https://classical-pianists.net/vii-b/carl-friedberg/chronology/)和[录音整理者](https://www.thepianofiles.com/carl-friedberg/)：Friedberg，勃拉姆斯第二钢琴协奏曲，1951-11-02，Stresemann 指挥 Toledo 交响乐团。另一组是[MusicBrainz 的 Schnabel 录音](https://musicbrainz.org/release/d2e1a47d-e016-4d16-82b1-da98574a473c/disc/10)，**同一奏鸣曲的两个乐章**，不是两套演出。不能凭目录中刚好只有一条，就把只有名字的用户收藏判为这次现场。

## Android 离线词典

`seed.py` 是 APK 和静态目录共用的入口。修改种子后，在本目录运行：

```sh
python3 bootstrap.py
python3 bootstrap.py --check     # 比对已提交的两个字节流，不写文件
python3 -m unittest discover -s tests
```

APK 中只有 **明文** `app/src/main/assets/classical/v1/bootstrap.json` 和原始 `bloom.bin`；两者合计以**未压缩**字节作 <1 MB 硬检查。不能把网上分片的 `.gz` 原样复制进 APK。两种导出共用同一个标准化、同名候选、外部身份对照和 Bloom 格式；下面的网页发布步骤不代替这个离线生成步骤。

- [人名、团体与异译表](data/core-people.tsv) 保存每一条的 Wikidata QID（可在 `https://www.wikidata.org/wiki/<QID>` 核验），规范英文和中文原始标签，以及 Mov 补的常用转写。可核对的 P434/对应 Open Opus 实体另列；同姓不是同一人。类别缩写：C 作曲、P 钢琴、D 指挥、V 小提琴、L 大提琴、O 管弦乐团、E 其他合奏团、I 机构（**不等于实演乐团**）。角色表示资料类别，不能代替标题中的具体演出证据。名单是离线起点，全量导入没有人数上限。
- [作品表](data/core-works.tsv) 的标准作品名、目录号和 Open Opus 原始行 ID 来自[公开全量 JSON](https://api.openopus.org/work/dump.json)（本次输入 SHA-256 为 `25ef13714c80b065187352b32870f734fb473382ab34a2cef1e840e36162cbae`）；另列多语种/常见序号写法。如同一作曲家有多个相同简称，别名单独保留多个候选，不能把一个 Op. 号下的不同子编号合并。整套《英国组曲》与 BWV 811 不是同一个标签；“临终七言”单凭标题不区分管弦乐、四重奏和清唱剧版本。补充作品/合集的出版者链接在 `seed_expanded.py`。勘误请同时改可读词表并重新生成两个资产。
- 验收范围：词典、来源和对照表不含用户历史或可播放 URL 的推断。没有能核对到 `v1/manifest.json` 的正式分片地址时，不猜服务域名；内置词典无需配置、无需联网即可用。

## 从唱片和公开目录扩充

构建不联网；采集是维护者自己手动启动的步骤。没有名气、中文译名或人数的门槛。建议先导入一批历史唱片，再沿实际录音关系扩展，而不是列出“值得收录的名人”。不要把私人 B 站收藏、账号或媒体搬运进目录。

| 输入 | 能得到什么 | 数据边界 |
|---|---|---|
| [Open Opus 全量作品快照](https://github.com/openopus-org/openopus_api/blob/master/ALLDATA.md) | 作曲家、时期、作品、曲类和编号 | 不按 popular/recommended 筛选。全量接口可能没有 ID，同一作曲家的同标题/副标题行保留为独立来源记录，不能证明是同一作品。 |
| [Wikidata JSON dump](https://www.wikidata.org/wiki/Wikidata:Database_download) | 职业、异译、年代、明确给出的 MusicBrainz ID | 两遍流读；用 SQLite 递归求 P279 子类闭包，再按 P106 查人，包括 classical pianist Q61996187、指挥、小提琴及作曲家。保留所有语言标签，无中文也收；粗略世纪不充当生卒年。单 QID 样本不能替代全量子类图。 |
| [MusicBrainz 核心 JSON dump](https://musicbrainz.org/doc/Development/JSON_Data_Dumps) / [Web Service](https://musicbrainz.org/doc/MusicBrainz_API) | 唱片 → 录音 → 作品和演奏关系，包括不在 Wikidata 的人 | 独立导入作品关系、录音关系与 artist-credit。曲目署名可能是作曲家，孤立署名只作候选。首发年不是录音年；未见乐团为未知。完整关系没有公开记录时不猜。 |

**取 Open Opus、从历史唱片开始扩展：**

```sh
python3 collect.py openopus --out downloads/openopus.json
# 录入唱片 Release MBID，可改用 --releases-file（每行一个）、--recording、--artist 或 --artists-file
python3 collect.py musicbrainz --release d2e1a47d-e016-4d16-82b1-da98574a473c --out downloads/mb
python3 catalog.py build --openopus downloads/openopus.json \
  --mb-works downloads/mb/work.ndjson --mb-recordings downloads/mb/recording.ndjson \
  --scoped-mb --out build/history
python3 catalog.py verify --out build/history --strict
```

MusicBrainz 默认按官方建议串行、间隔至少 1.1 秒；遵守 Retry-After。按 artist 浏览只覆盖该接口返回的署名，**不保证抓到所有伴奏/指挥关系**。用 release 或 recording ID 可直接走录音，不要求演奏家出现在唱片封面。大量资料请优先使用官方快照，不要用 Web Service 枚举全站。SQLite 逐条记进度；中断后使用同一目录续跑。新一轮官方时间点请用新的输入目录。只在已知输入是一组古典录音时使用 `--scoped-mb`。

**整库/冷门扩展：** 从 [Wikimedia 官方 dump](https://dumps.wikimedia.org/wikidatawiki/entities/) 取得 `latest-all.json.bz2`，从 [MetaBrainz 镜像](https://metabrainz.org/datasets) 取得同一快照的 `work.tar.xz` 和 `recording.tar.xz`。Wikidata 原始快照很大（另需磁盘用于 SQLite）；不需先解压到磁盘。

```sh
python3 catalog.py build --out build/archive --openopus downloads/openopus.json \
  --wikidata downloads/latest-all.json.bz2 \
  --mb-works downloads/work.tar.xz --mb-recordings downloads/recording.tar.xz
python3 catalog.py verify --strict --out build/archive
```

全量 MusicBrainz 输入默认只接受可识别的古典作品类型、显式已知作品，或确认作曲家的作品。漏标的作品可用一份人工圈定的来源快照另行导入；不能把整站流行录音都当作古典演出。小批量 smoke 可用 `python3 collect.py wikidata-items Q714276 Q213688`。通过 `--same-as authoritative-links.json` 补充经过核对的外部 ID 等价关系，而不是靠同名合并。内置的交叉表还逐条核对了 Wikidata 的 QID 与 P434（MusicBrainz 艺人 ID），避免同一 Argerich 或 Friedberg 因多个来源变成多人；被公开源重复占用的未核实 ID 不强行合并。构建保留实体来源链接、每个输入文件的 SHA-256 和总行数。默认种子中没有发行方公开日期证据的演奏者不强行补年份。外部输入快照原样保存在本机；产物/下载不会被 Git 提交。

作品体裁不直接照搬数据库里宽泛的「舞台」「独奏」分组。例：[柴可夫斯基三部芭蕾](https://en.tchaikovsky-research.net/pages/Ballets)、[拉威尔《波莱罗》的手稿](https://www.themorgan.org/music-manuscripts-and-printed-music/115508)都不是歌剧；标题写明是小提琴独奏的巴赫帕蒂塔，也不标记为键盘作品。

## 发布与验收

- 把 **整个 `build/site/`**（或 `build/archive/`）作为静态站发布到 Pages、R2 或任意 HTTPS 静态主机，保持相对目录即可。网站没有字体、CDN、服务端、定时轮询；查询只读本域少数分片。完整原子发布，避免同一 URL 上新旧 manifest、分片混用。建议生产基址用不可变版本目录，例如 `/catalog/<revision>/`，保留客户端仍在用的旧版本。不要在旧版本中替换单个同名文件。Cloudflare Pages 可直接上传构建目录；无需部署 API。
- `.gz` 默认按已压缩的二进制静态文件上传（不要再 gzip 一次）。浏览器也支持主机透明解压并保留 Content-Encoding 的情况；会分别校验压缩或原文 SHA-256。Android 约束与机器可读字段见 [PROTOCOL.md](PROTOCOL.md)。
- `catalog.py verify --strict` 核验文件哈希、完整桶序、所有已知键无 Bloom 假阴、两类独立非实体样本拒绝率及 L0 压缩字节。它会列出每个分片族的 p50、p95、最大字节及超出 15 KiB 的桶数。**不会删掉冷门人物或同名作品来凑数字**。网页测试：装 Playwright / Chromium 后运行 `CHROMIUM_PATH=/path/to/chromium python3 tests/browser_smoke.py build/site`。
- **识别质量另算**：[49 条带金标准的标题及 3 组演出对照](data/recognition-cases.json) 包含用户提供的坑和合成难例，不是用户私有收藏样本。导出 `python3 benchmark.py --inputs > inputs.ndjson` 给实际识别器；其 NDJSON 结果再送进 `python3 benchmark.py --predictions predictions.ndjson`。每行含 `id` 及被测字段。没有结果、漏字段、多报、将不确定项硬判，或聚类关系错误都会失败。PR1 不能通过自填预期给 Android 识别器打分。
- [实跑基准与未测边界](BENCHMARK.md)。这里不接触 APK、upstream 数据库、GitHub/WebDAV 同步；无后台任务。
- 资料许可：[Open Opus 公有领域](https://openopus.org/)、[Wikidata CC0](https://www.wikidata.org/wiki/Wikidata:Licensing)、[MusicBrainz 核心数据 CC0](https://musicbrainz.org/doc/MusicBrainz_Database#Core_data)。MusicBrainz 不取非核心标签、评分、用户注释，无音频、封面或唱片说明书。简繁表取自 [OpenCC TSCharacters](https://github.com/BYVoid/OpenCC/blob/d2d21fda6606efb7b39bcc0225a8d2e567836651/data/dictionary/TSCharacters.txt)，保留每个字符的默认单字变体、删除恒等项，以 `make_fold.py` 生成；[Apache 2.0 原许可证](licenses/OpenCC-Apache-2.0.txt)随源码及站点发布。
