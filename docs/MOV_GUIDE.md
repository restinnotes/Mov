# 使用指南

::: only android
常用操作、播放页手势、多 P 选集、混排歌单与 AI 整理图解。按模块查全部功能见 [功能一览](MOV_FEATURES.md)。
:::

::: only windows
常用操作、右侧栏、多 P 选集、混排歌单、AI 整理与快捷键图解。按模块查全部功能见 [功能一览](MOV_FEATURES.md)。
:::

::: web
常用操作、播放手势、多 P 选集、混排歌单、AI 整理与快捷键图解。按模块查全部功能和双端差异见 [功能一览](MOV_FEATURES.md)。
:::

## 播放与分 P {#playback}

### 点歌与队列规则

- 搜索点歌会**临时插播**，播完自动接回原队列。
- 逐首点「下一首播放」后点的排前面；多选后点保持原序。
- 切错歌单可立刻点「撤销」，或在队列里点「恢复上一个播放队列」（保留最近一次）。

### 播放页与队列

::: only android
- 队列里**长按曲目**可多选或拖拽排序（也可在右上角菜单进入）；同稿件多 P 分组支持整组拖拽、合并被拆散的分 P 或整组移到队尾。
- 播放页右上角「更多」可查看封面原图，最底部「自定义播放页按钮」可自选 0–7 个按钮放在主界面，未选的自动收纳进菜单。

![Android · 播放页手势](../website/help/player.webp)
:::

::: only windows
- 曲目标题上**右键**可查看并复制完整标题（B 站多 P 曲目可一并查看所属投稿原题）。
- 队列中同稿件多 P 分组支持整组拖拽排序、合并被拆散的分 P、整组移到队尾或移除整组。

![Windows · 队列与右侧栏](../website/help/queue.webp)
:::

::: web
- **Android**：队列里长按曲目可多选或拖拽排序；播放页右上角「更多」可查看封面原图，最底部可自定义播放页主界面的 0–7 个快捷按钮。
- **Windows**：曲目标题上**右键**可查看并复制完整标题（多 P 曲目可一并查看所属投稿原题）。
- **双端队列**：同稿件多 P 分组支持整组拖拽排序、合并被拆散的分 P、整组移到队尾或移除整组。

![Android · 播放页手势](../website/help/player.webp)

![Windows · 队列与右侧栏](../website/help/queue.webp)
:::

### 原稿标题与乐章跳转

::: only android
带章节的投稿，进度条上也会标出乐章刻度。

![Android · 章节与时间点](../website/help/chapters.webp)
:::

::: only windows
带章节的投稿会在进度条标出乐章刻度；简介和评论里的蓝色时间点都能直接点跳。
:::

::: web
带章节的投稿会在进度条标出乐章刻度；简介和评论里的蓝色时间点都能直接点跳。

![Android · 章节与时间点](../website/help/chapters.webp)
:::

### 多 P 选集与只收几 P {#multip}

点开多 P 投稿里的任意一 P，会自动按原顺序排入这条投稿剩下的分 P，不会把整个合集或整张专辑都塞进来。

::: only android
![Android · 打开选集并多选](../website/help/parts.webp)
![Android · 勾选加入歌单](../website/help/selected.webp)
:::

::: only windows
点分 P 徽标打开选集：

![Windows · 多选分 P](../website/help/selection.webp)
:::

::: web
Android 在播放页**长按封面**打开选集，Windows 点分 P 徽标打开选集：

![Android · 打开选集并多选](../website/help/parts.webp)
![Android · 勾选加入歌单](../website/help/selected.webp)

![Windows · 多选分 P](../website/help/selection.webp)
:::

### 定时停止 {#timer}

::: only android
![Android · 播完当前歌曲后停止](../website/help/timer.webp)
:::

::: only windows
除按分钟倒计时外，还可选「播完当前歌曲 / 播放列表后停止」，不掐断乐章。
:::

::: web
![Android · 播完当前歌曲后停止](../website/help/timer.webp)
:::

### 自动音量均衡与单曲增强 {#loudness}

自动音量均衡按单曲将响度对齐到 `-18 LUFS`、峰值封顶 `-1 dBTP`，**不做动态压缩**，不会把交响乐的高潮压扁。

::: only android
遇到电平偏小的历史录音，可在播放页「音效」里开启自动音量均衡，或拉高「当前音频增强」；面板会根据 B 站 / YouTube 响度元数据或本地峰值实测标出无损安全上限，超过会提醒可能削波。
:::

::: only windows
把全局音量拉到 100% 后，音量条右侧会出现 **`+` 增强按钮**；点开可调节「当前音频增强」（附无损安全上限提示）并一键开关自动音量均衡。
:::

::: web
遇到电平偏小的历史录音，可按需开启自动音量均衡或单独增强当前曲目（按峰值元数据或本地实测标出无损安全上限）：

- **Android**：在播放页「音效」里调节。
- **Windows**：把全局音量拉到 100% 后，点音量条右侧出现的 **`+`** 打开浮层调节。
:::

### 播放页背景与封面比例 {#visuals}

播放页提供 4 档背景：**纯色强调**（默认，低功耗）、**封面模糊**（低功耗，Android 需 12+）、**柔和流光**（24fps 中功耗）、**全效流光**（60fps 高功耗），在「设置 → 外观与显示」切换；暂停、切后台或熄屏时都会自动停帧。

::: only windows
Windows 端还可在「设置 → 外观与显示」切换封面比例：**方形 (1:1)** 或 **跟随平台**（保留 B 站 4:3 / 16:10 等原图比例）。
:::

::: web
Windows 端还可在「设置 → 外观与显示」切换封面比例（方形 1:1 或跟随平台原图比例）。
:::

## 找歌与歌单 {#library}

### 跨平台混排歌单

::: only android
本地音频与四个平台可混进同一张歌单。

![Android · 歌单批量管理与排序](../website/help/playlistandroid.webp)
:::

::: only windows
![Windows · 跨平台混合歌单](../website/help/playlist.webp)
:::

::: web
![Android · 歌单批量管理与排序](../website/help/playlistandroid.webp)

![Windows · 跨平台混合歌单](../website/help/playlist.webp)
:::

### 聚合搜索与折叠结果

需要会员或暂不可播的曲目默认折在搜索结果底部，点开可看。

::: windows
![Windows · 聚合搜索](../website/help/search.webp)
:::

::: only android
### 贴链接、导入歌单与频道

- **导入歌单**：媒体库点链接图标，粘贴 YouTube 公开、网易云或 B 站收藏夹链接。
- **逛 YouTube 频道**：播放页点作者名可看该频道全部历史投稿。

![Android · 探索页粘贴链接直达](../website/help/explorelink.webp)
:::

::: only windows
### 导入外部歌单

媒体库点链接图标，粘贴 YouTube 公开、网易云、QQ 音乐或 B 站收藏夹链接即可导入。
:::

::: web
### 贴链接、导入歌单与频道

- **导入歌单**：媒体库点链接图标，粘贴 YouTube 公开、网易云或 B 站收藏夹链接（Windows 同支持 QQ 音乐歌单）。
- **逛 YouTube 频道（Android）**：播放页点作者名可翻看全部历史投稿。

![Android · 探索页粘贴链接直达](../website/help/explorelink.webp)
:::

### 首页筛选多位 UP 主

::: only android
![Android · 首页筛选多位 UP 主](../website/help/feedfilter.webp)
:::

::: only windows
首页「更新」里可同时勾选多位关注的 UP 主。
:::

::: web
![Android · 首页筛选多位 UP 主](../website/help/feedfilter.webp)
:::

### 切换古典曲名中 / 英文

::: only android
「设置 → 通用 → 语言」（切换后重启生效）。
:::

::: only windows
「设置 → 外观与显示 → 古典曲目名称语言」。
:::

::: web
- **Android**：「设置 → 通用 → 语言」（重启生效）。
- **Windows**：「设置 → 外观与显示 → 古典曲目名称语言」。
:::

## 智能歌单、统计与 AI 整理 {#smart}

### 智能歌单

::: only android
![Android · 智能歌单](../website/help/smartandroid.webp)
:::

::: only windows
![Windows · 智能歌单](../website/help/smart.webp)
:::

::: web
![Android · 智能歌单](../website/help/smartandroid.webp)

![Windows · 智能歌单](../website/help/smart.webp)
:::

### 实听时长统计与 AI 整理 {#review}

合演录音每位演奏者各自计入时长。AI 整理只修本机分类，不改原标题和歌单顺序，可随时撤销；Mov. 不会自动上传给任何 AI（曲目多时选「用文件整理」）。

::: only android
不想记录本机统计可在「设置 → 关于」关掉「记录本机收听统计」。

![Android · 实听时长统计](../website/help/reviewentry.webp)
![Android · 导出清单](../website/help/reviewexport.webp)
:::

::: only windows
![Windows · 播放统计与 AI 整理](../website/help/reviewpc.webp)
:::

::: web
Android 如不想记录本机统计，可在「设置 → 关于」关掉「记录本机收听统计」。

![Android · 实听时长统计](../website/help/reviewentry.webp)
![Android · 导出清单](../website/help/reviewexport.webp)

![Windows · 播放统计与 AI 整理](../website/help/reviewpc.webp)
:::

::: windows
## 快捷键 {#reference}

### Windows 快捷键

输入框、中文输入法候选态或弹窗打开时自动让位，不会误触。

| 按键 | 作用 |
| --- | --- |
| `Space` | 播放 / 暂停 |
| `↑` / `↓` | 展开 / 收起播放页 |
| `Ctrl` + `←` / `→` | 上一首 / 下一首 |
| `Alt` + `←` / `→` | 返回上一页 / 前进一页 |
| `Ctrl` + `F` | 页内筛选 / 队列搜索 |
| `Ctrl` + `K` | 全局搜索 |
| `Esc` | 退出输入 / 关闭弹窗或播放页 |
:::

::: web
想按模块查阅全部功能、设置入口与双端完整差异，见 [功能一览](MOV_FEATURES.md#platform-diff)。
:::
