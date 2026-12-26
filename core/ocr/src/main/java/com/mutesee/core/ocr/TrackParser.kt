package com.mutesee.core.ocr

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** One recognized character/word with its bounding box in bitmap pixels. */
data class OcrSymbol(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

/** One line of recognized text with its bounding box in bitmap pixels. */
data class OcrBlock(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val confidence: Float = 1f,
    val symbols: List<OcrSymbol> = emptyList(),
)

/** Result of one OCR pass; boxes are in pixels of the bitmap passed to [OcrEngine]. */
data class OcrResult(
    val blocks: List<OcrBlock>,
    val imageWidth: Int,
    val imageHeight: Int,
    val playlist: ParseResult? = null,
)

/** One song found in an OCR result. */
data class ParsedTrack(
    val title: String,
    val artist: String = "",
    val album: String = "",
    val rawText: String = "",
    val confidence: Float = 0f,
)

/** Songs parsed from one screenshot. */
data class ParseResult(
    val tracks: List<ParsedTrack>,
    val lowConfidence: Boolean,
)

/**
 * Rebuilds visual lines from OCR boxes and turns them into title/artist pairs.
 * Pure Kotlin so every rule is covered by JVM unit tests.
 */
object TrackParser {
    // Compiled once, including rules used repeatedly for each line and each badge.
    private object Patterns {
        val featuredName = Regex("(?i)\\b(?:feat|ft)\\.?\\s+([一-鿿]{3,})(?=[,，、)）])")
        val splitCredits = Regex("[/、,，&]")
        val confusedIs = Regex("\\b([A-Za-z]+) ls\\b")
        val playlistControl = Regex(
            "^(?:搜索(?:本歌单|歌单内|列表内|本列表)(?:的)?(?:歌曲|音乐)?|(?:下载|收藏|添加)全部(?:歌曲)?|" +
                "添加到(?:歌单|播放列表)|(?:开通|续费)(?:豪华|音乐|超级)?VIP(?:畅听|免费听|畅享)(?:全部|更多)?(?:歌曲|音乐))$",
            RegexOption.IGNORE_CASE,
        )
        val creditBadge = Regex("^(?:Hi-?Res|VIP|HQ|SQ|HR)[)）\\]]?\\s+", RegexOption.IGNORE_CASE)
        val sourceCount = Regex("^\\d+\\s*首\\s*[来來][自自]")
        val shortNumber = Regex("^\\d{1,3}$")
        val tinyTilde = Regex("^[A-Za-z]{1,3}[~～]+$")
        val indexLabel = Regex("^[^\\d\\s]{0,1}\\s*\\d{1,4}$")
        val spuriousCoverPrefix = Regex("^[国國园回][\\u4e00-\\u9fff]{2,4}[-–—][A-Za-z]")
        val playlistHeading = Regex("^(歌曲|歌单|歌單|播放列表|我的音乐|我的音樂)\\s*[A-Za-z]{1,8}$")
        val bracketedQuality = Regex("^[\\[\\(（【]\\s*(?:HQ|VIP|vIP|SQ|sQ|HR|Hi-?Res|HI-?Res|H-?Res|sa|Sa|Ea|VE|VP|HO|EHO|MV|vip|hq|sq)\\s*[\\]\\)）】]\\s*")
        val qualityToken = Regex("^((?:EHO|HO|Ho|hO|Ea|VE|Ve|VP|Vp|vIP|vuIP|VIP|Hi-?Res|HI-?Res|H-?Res|HR|HQ|SQ|sa|Sa|sQ)[\\]\\)）】|]*\\s+)(?=[A-Z\\u3040-\\u30ff\\uac00-\\ud7a3\\u4e00-\\u9fff0-9])")
        val doubleNumber = Regex("^((?:\\d{1,2}|[A-Z]{1,2})\\s+(?:\\d{1,2}|[A-Z]0)\\s+)(?=[A-Z\\uac00-\\ud7a3\\u4e00-\\u9fff])")
        val b50 = Regex("^B50(?=\\d)")
        val suffixClosed = Regex("\\s*[\\(（]\\s*([^()（）]{1,8})\\s*[\\)）]$")
        val suffixOpen = Regex("\\s*[\\(（][^()（）]{0,8}$")
        val sectionLabel = Regex("^(专辑|专辑列表|歌单|歌手|视频|电台|播客|本地音乐|下载|最近播放)\\s*\\d*$|^歌曲\\s*\\d{2,}$|^(曲|アルバム|アーティスト|プレイリスト|ランキング)\\s*\\d*$")
        val clockLabel = Regex("^(上午|下午|中午|晚上|凌晨|傍晚|早上|오전|오후)\\s*\\d{1,2}[:：]\\d{2}")
        val speedLabel = Regex("^\\d+(\\.\\d+)?[KM]?/s")
        val songCount = Regex("^[¢©•·●\\s]*\\d{1,3}\\s*首$")
        val playLabel = Regex("^(全部|随机)播放.*播放$")
        val qualityLabel = Regex("^(res|hq|sq|vip|ho|so|hi-res|h-res|hires)$")
        val countSuffix = Regex(".*[·•・]\\s*\\d+\\s*首$")
        val searchLabel = Regex("^[QqＯO]?\\s*(搜索|捜索|検索|搜歌)$")
        val networkLabel = Regex("^\\d+G\\b.*")
        val percentLabel = Regex("^[A-Za-z0-9@ ]{1,10}\\d+%$")
        val apostropheNumber = Regex("^['’]\\d{1,3}$")
        val selectAll = Regex("^[vV]?전체\\s*선택$")
        val emptyKorean = Regex(".*(곡\\s*목록이\\s*없습니다|노래가\\s*없습니다).*")
        val combinedClock = Regex(".*[①-⑳]\\d{1,2}[:：]\\d{2}@.*")
        val koreanCount = Regex("^[가-힣]{1,3}\\s*\\d{1,3}$")
        val latinLetter = Regex("^[A-Za-z]$")
        val numberLetter = Regex("^\\d{1,2}[A-Z]$")
        val dash = Regex("[-–—]")
        val bracketBadge = Regex("^[\\[\\(（【][^\\]\\)）】]{1,12}[\\]\\)）】]?\\s*")
        val shortBadge = Regex("^[(\\[]?[A-Za-z0-9@¥$©®]{2,8}[\\])）】]?$")
        val qualityStem = Regex(
            "(超清母带|超清母帶|超清|清母带|濟母带|濟母帶|清母|濟母|濟每|济母|济每|清每|清世|濟世|济世|母带|母帶|无损音质|无损|無損|臻品|独家|獨家|原唱|高清|杜比全景声|全景声|沉浸声)",
        )
        val numericPair = Regex(
            "^((?:\\d{1,2}|[A-Z]{1,2})\\s+(?:\\d{1,2}|[A-Z]0)\\s+)(?=[A-Z\\uac00-\\ud7a3])",
        )
        val openBadge = Regex("^[\\(（]\\s*(?:HQ|VIP|vIP|SQ|HR|Hi-?Res|HI-?Res|H-?Res|sa|Sa|Ea|VE|VP|HO|EHO)\\s+")
        val brokenBadge = Regex(
            "^((?:EHO|HO|Ho|hO|Ea|VE|Ve|VP|Vp|vIP|vuIP|E-?Res|H-?Res|Hi-?Res|HI-?Res|E[家園回]|HO)[\\]\\)）】|]*\\s*)(?=[\\u3040-\\u30ff\\u4e00-\\u9fffA-Za-z])",
        )
        val leadingLetter = Regex("^[A-HJ-Z](?=[\\u3040-\\u30ff\\uac00-\\ud7a3\\u4e00-\\u9fff])")
        val kanaIcon = Regex("^の(?=[\\u4e00-\\u9fff])")
        val spacedIcon = Regex("^[国國园回图圖画畫圆圓囯固]\\s+(?=[A-Za-z])")
        val snakeBadge = Regex("\\s*[A-Za-z]{0,3}\\s*[蜂蝗建蝰蝮]?蛇[全金]景[\\]\\)）】]*$")
        val trailingQuality = Regex(
            "\\s*(?:VIP|vIP|vuIP|Hi-?Res|H-?Res|HQ|SQ|HO|So|so|SQ|VP|Vp|vip|hq|sq)(?:\\s+(?:Hi-?Res|HO|So|SQ|HQ))?$",
        )
        val vIcon = Regex("^[vV](?=[\\u4e00-\\u9fff])")
        val cjkIcon = Regex("^[0-9]{0,2}[国國园回图圖画畫圆圓囯固]+")
        val latinBadge = Regex(
            "^((?:HR|HQ|SQ|VIP|MV|VP|MP|DSD|FLAC|APE|Hi-?Res|HI-?Res|sQ|Sq|sq|s0|sO|S0|SO|sa|Sa|so|So|Ha|Ho|h0|H0|5a|5A|6EE|hq|vip|AY|MG)[\\]\\)）】|]*\\s*)(?=[A-Z\\u3040-\\u30ff\\uac00-\\ud7a3\\u4e00-\\u9fff0-9(（\\[])",
        )
        val spacedLatinBadge = Regex(
            "^((?:HR|HQ|SQ|VIP|MV|VP|MP|DSD|FLAC|APE|Hi-?Res|sQ|Sq|sq|s0|sO|S0|SO|sa|Sa|so|So|Ha|Ho|h0|H0|5a|5A|6EE|hq|vip)[\\]\\)）】|]*\\s+)(?=[A-Za-z\\u3040-\\u30ff\\uac00-\\ud7a3\\u4e00-\\u9fff])",
        )
        val numericBadge = Regex(
            "^((?:50|40|o0|O0|0o|00|0E|0e|0w|0W|0m|0M|0f|0F|6F|6E|6P)[\\]\\)）】|]*\\s*)(?=[A-Z\\u3040-\\u30ff\\uac00-\\ud7a3\\u4e00-\\u9fff])",
        )
        val spacedBadge = Regex("^([A-HJ-Z])[\\]\\)）】|]*\\s+(?=[A-Za-z\\u3040-\\u30ff\\uac00-\\ud7a3\\u4e00-\\u9fff])")
        val digitBadge = Regex("^[1-9]\\s+(?=[A-Z\\u3040-\\u30ff\\uac00-\\ud7a3\\u4e00-\\u9fff])")
        val iconPrefix = Regex("^[●•·¢©¨]\\s*[oO0]?\\d?\\s*(?=[\\u4e00-\\u9fffA-Za-z])")
        val symbolTag = Regex("^[¢©¨0-9]([\\]\\)）】]*)(?=[A-Z\\u4e00-\\u9fff])")
        val twoDigits = Regex("^\\d{1,2}$")
        val creditNote = Regex("\\s*[|｜]?\\s*(原唱|原曲|翻唱)\\s*[:：]")
        val leadingTag = Regex("^[（(]\\s*([A-Za-z0-9]{1,6})\\s*[）)]\\s*([^\\s.].*)$")
        val leadingArtist = Regex("^[（(]\\s*([^）)]{1,20})\\s*[）)]\\s*[.。·•・、,]\\s*([^\\s].*)$")
        val versionLabel = Regex("^(日文版|中文版|英文版|粤语版|国语版|伴奏版?|纯音乐|现场版|重制版|完整版|正式版|翻唱版)")
    }

    private const val MaxTracks = 100

    private val timeOnly = Regex("^\\d{1,2}:\\d{2}(?::\\d{2})?$")
    private val rightMetaTime = Regex("^\\d{1,2}[:：]?\\d{2}\\s*[&+•·]?$")
    private val trailingDuration = Regex("\\s*[•·\\-–—]?\\s*\\d{1,2}[:：]\\d{2}\\s*[&+]?$")
    private val pureIndex = Regex("^(\\d{1,3}|[一二三四五六七八九十]+)[.、)）:：]?$")
    // "1. 晴天" / "01、晴天" / "1 晴天" are numbered rows; a plain leading number in a
    // title like "7 Years" or "2002" is part of the song name and must stay intact.
    private val leadingIndex = Regex(
        "^([0-9]{1,3}|[一二三四五六七八九十]+)(?:[.、)）]\\s*|[:：]\\s*(?=[\\u3040-\\u30ff\\uac00-\\ud7a3\\u4e00-\\u9fff《【（(])|\\s+(?=[\\u3040-\\u30ff\\uac00-\\ud7a3\\u4e00-\\u9fff《【（(])|\\s+(?=[A-Z]{2,}))(.+)$",
    )
    private val playCount = Regex("^[\\d.,]+\\s*[万亿wkWK]?\\s*(播放|次播放|播放量|次|人听过|人关注|人收藏|人收藏过|评论|条评论)$")
    private val countSummary = Regex("^(共|已选|已播放|剩余)\\s*\\d+.*$")
    // "共7首·320次播放" / "7首 320次播放" / "185首歌曲·大于5小时" / "108首·大于5小时"
    private val countsLine = Regex(
        "^(共\\s*)?\\d+\\s*首(\\s*(歌曲|单曲|曲目))?(\\s*[·|｜/,，].*)?$|^\\d+\\s*次?播放(量)?$|^.*共\\s*\\d+\\s*首.*$|^\\d+\\s*首歌曲.*$|^(全)?\\d+\\s*曲(\\s*(・|·|\\s).*)?$|^\\d+\\s*(曲|songs?)\\b.*$|^(총\\s*)?\\d+\\s*곡(\\s*(·|•|\\s).*)?$",
    )
    private val listMarker = Regex("^(歌曲列表|노래\\s*목록|곡\\s*목록)(\\s*[（(].*)?$")
    private val playAllLine = Regex("^[Xx(（]?(播放全部|放全部|部播放|全部播放|全部[无無]?番放|[无無]番放|全部[随隨]机|随机播放|全部随机|播放全邵|すべて再生|全曲再生|シャッフル再生|ランダム再生|全曲シャッフル|再生する|전체\\s*재생|전체\\s*듣기|셔플\\s*재생|랜덤\\s*재생|모두\\s*재생|함품).*$")
    private val playAllMarker = Regex("((?:播|攝|摄)?放全部|(?:全部)?[无無]?番放|部播放|全部播放|全部[随隨]机|随机播放|全部随机|播放全邵|すべて再生|全曲再生|シャッフル再生|ランダム再生|全曲シャッフル|播放\\s*[（(]\\s*\\d+|전체\\s*재생|전체\\s*듣기|셔플\\s*재생|랜덤\\s*재생|모두\\s*재생|함품)")
    private val playAllWord = Regex("^(播放全部|全部播放|攝放全部|随机播放|全部随机|すべて再生|全曲再生)")
    private val symbolsOnly = Regex("^[\\p{Punct}\\s·•・—–\\-_,，。！？；：（）()【】\\[\\]《》¨‥…]+$")
    private val separatorRegex = Regex("\\s[-–—]\\s|｜|\\s\\|\\s")
    private val nonWord = Regex("[\\s\\p{Punct}·•・，。！？；：、（）()【】\\[\\]《》]+")
    private val dashSplit = Regex("\\s+[-–—]\\s+")
    private val qualitySuffix = Regex(
        "\\s*[\\[（(【]\\s*(?:MV|HQ|SQ|VIP|HR|原唱|独家|獨家|超清母带|超清母帶|无损|無損|高清)\\s*[\\]）)】]$",
        RegexOption.IGNORE_CASE,
    )
    private val trailingBadge = Regex(
        "\\s+(?:MV|HQ|SQ|VIP|HR|DSD|FLAC|APE|Hi-?Res|4K|原唱|独家|獨家|超清母带|超清母帶|超清|母带|母帶|无损|無損|杜比全景声|全景声|沉浸声|臻品|[Hh][AaOo]|sQ|sa|So|[Ss]0|5[0aA])$",
        RegexOption.IGNORE_CASE,
    )
    private val swipeHint = Regex("(横滑|橫滑|左右[滑横劃]|[滑橫]动可|切[换換]上下[首曲]|上下[首曲].{0,2})")
    private val trailingGarbledBadge = Regex("\\s*[国國回园][wW回]?$")

    private val ambiguousTitles = setOf("home", "music", "more", "history", "喜欢", "我喜欢", "收藏", "全部")
    private fun possibleTitle(text: String): Boolean =
        text.lowercase() in ambiguousTitles || Patterns.latinLetter.matches(text)

    private val uiWords = setOf(
        "imusic", "<unknown>", "unknown",
        "播放", "暂停", "评论", "关注", "分享", "下载", "歌词", "音质", "倍速", "随机播放",
        "单曲循环", "列表循环", "顺序播放", "收藏", "喜欢", "更多", "搜索", "取消", "确定",
        "完成", "上一步", "下一步", "全选", "歌单", "歌曲", "正在播放", "播放全部", "收藏全部",
        "批量操作", "多选", "删除", "添加", "返回", "音乐", "发现", "推荐", "我的", "首页",
        "排行榜", "歌单广场", "本地音乐", "最近播放", "我的喜欢", "我喜欢的音乐", "播放列表",
        "评论数", "点赞", "转发", "更多操作", "展开", "收起", "无损", "高清", "超清", "杜比全景声",
        "沉浸声", "全景声", "臻品", "母带", "独家", "原唱", "翻唱", "vip", "mv", "sq", "hq",
        "新歌", "热歌", "猜你喜欢", "每日推荐", "播放队列", "当前播放", "接下来播放",
        "排序", "筛选", "管理", "编辑", "创建歌单", "收藏歌单", "相似歌曲", "相关推荐", "输入歌名",
        "liked songs", "your library", "媒体库", "你的媒体库", "资料库", "我的音乐", "我喜欢",
        "recently played", "now playing", "browse", "playlists", "albums", "artists",
        "shuffle", "play all", "download", "more", "queue", "up next", "search", "歌曲名",
        "歌手", "专辑", "艺术家", "文件夹", "详情", "全部播放", "全部随机", "历史", "设置",
        "会员", "消息", "动态", "关注", "粉丝", "全部", "歌单广场", "推荐歌单", "精彩歌单",
        "歌曲列表", "播放次数", "添加时间", "排序方式", "多选", "选择", "完成",
        "chansons", "artistes", "songs", "home", "library", "browse", "settings", "history",
        "电台", "播客", "广播", "本地", "下载管理", "最近", "发现音乐", "私人FM", "视频",
        "再生", "シャッフル", "すべて再生", "全曲再生", "プレイリスト", "アルバム", "アーティスト",
        "曲", "検索", "ホーム", "マイ音楽", "ライブラリ", "ランキング", "お気に入り", "最近再生した曲",
        "曲名", "歌手名", "アルバム名", "もっと見る", "閉じる", "キャンセル", "決定", "完了",
        "日語", "日语", "日文", "日本語", "j-pop", "jpop", "japanese",
        "재생", "전체재생", "전체듣기", "셔플", "셔플재생", "랜덤재생", "모두재생", "일시정지",
        "플레이리스트", "노래", "앨범", "아티스트", "검색", "홈", "라이브러리", "보관함",
        "좋아요", "최근재생", "최근재생한곡", "곡", "전체", "다운로드", "설정", "더보기",
        "취소", "확인", "완료", "닫기", "음악", "추천", "차트", "인기", "신곡", "내음악", "플레이",
        "精选", "精選", "함품", "v전체선택", "전체선택",
    )

    fun parse(result: OcrResult): ParseResult = parse(
        blocks = result.blocks,
        imageWidth = result.imageWidth.toFloat(),
        imageHeight = result.imageHeight.toFloat(),
    )

    /** Parses plain text (one song per line), e.g. a playlist shared as text. */
    fun parseText(text: String): ParseResult {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val blocks = lines.mapIndexed { index, line ->
            val top = index * 80f
            OcrBlock(
                text = line,
                left = 0f,
                top = top,
                right = 1000f,
                bottom = top + 48f,
                confidence = 1f,
            )
        }
        return parse(blocks, 0f, 0f, allowPairing = false)
    }

    /**
     * Parses [blocks] laid out inside an image of [imageWidth] × [imageHeight] pixels.
     * [imageHeight] = 0 disables top/bottom chrome filtering (used by text-only and unit tests).
     */
    fun parse(
        blocks: List<OcrBlock>,
        imageWidth: Float,
        imageHeight: Float = 0f,
        allowPairing: Boolean = true,
    ): ParseResult {
        val prepared = prepareBlocks(blocks, imageWidth, imageHeight)
        if (prepared.isEmpty()) return ParseResult(emptyList(), lowConfidence = true)
        var lines = clusterLines(prepared)

        // A "play all / shuffle all" button marks the end of the playlist header. Anything
        // above it (cover, title, description, counters, buttons) is chrome, not a song.
        var markerFound = false
        if (imageHeight > 0f) {
            val markerIndex = lines.indexOfFirst { line ->
                val text = line.text.trim().trim { !it.isLetterOrDigit() }.trim()
                val centerY = (line.top + line.bottom) / 2f
                if (centerY >= imageHeight * 0.45f) return@indexOfFirst false
                if (listMarker.matches(text)) return@indexOfFirst true
                playAllMarker.containsMatchIn(text) && text.length <= 24
            }
            if (markerIndex >= 0) {
                markerFound = true
                val markerBottom = lines[markerIndex].bottom
                lines = lines.filterIndexed { index, line ->
                    index >= markerIndex && (line.top + line.bottom) / 2f >= markerBottom
                }
            }
        }

        // Apps without a recognizable "play all" button (Melon, Spotify, YouTube Music, some
        // NetEase pages) still put covers, titles, tabs and card captions above the song list.
        // The song list itself is a run of rows that share the same left margin and title height
        // and each have a smaller secondary line right below; start there.
        if (imageHeight > 0f && imageWidth > 0f && !markerFound) {
            val start = findListStart(lines, imageWidth, imageHeight)
            if (start > 0) lines = lines.drop(start)
        }

        val cleanedLines = ArrayList<TextLine>(lines.size)
        // A playlist page may open with a promo banner (a very wide, long line in the top
        // third) followed by its description line; neither is a song.
        val cardSubtitles = HashSet<Int>()
        if (imageHeight > 0f) {
            for (i in lines.indices) {
                val t = clean(lines[i].text).trim()
                if (Patterns.sourceCount.containsMatchIn(t)) {
                    cardSubtitles.add(i)
                    if (i > 0) cardSubtitles.add(i - 1)
                }
            }
        }
        var bannerActive = false
        for ((lineIndex, line) in lines.withIndex()) {
            var text = clean(line.text).trimStart('|', '｜', '·', '•').trim()
            if (lineIndex in cardSubtitles) continue
            if (imageHeight > 0f && imageWidth > 0f) {
                val centerY = (line.top + line.bottom) / 2f
                val topArea = centerY < imageHeight * 0.32f
                val wide = (line.right - line.left) >= imageWidth * 0.75f
                if (topArea && wide && text.length >= 24) {
                    bannerActive = true
                    continue
                }
                if (bannerActive && topArea && text.length >= 12 && !line.numbered) continue
            }
            if (text.isEmpty()) continue
            var numbered = line.numbered
            stripIndex(text)?.let {
                text = it
                numbered = true
            }
            text = text.trimStart('|', '｜', '·', '•').trim()
            if (text.isEmpty()) continue
            if (isNoise(text) && !Patterns.shortNumber.matches(text)) {
                // Some titles are also tab labels. Require a nearby, aligned artist line.
                if (!allowPairing || !possibleTitle(text)) continue
                val below = lines.getOrNull(lineIndex + 1) ?: continue
                if (below.top - line.bottom !in -0.15f * line.height..0.85f * line.height ||
                    abs(below.left - line.left) > max(12f, imageWidth * 0.08f) ||
                    below.height > line.height * 0.92f || isNoise(clean(below.text))
                ) continue
            }
            cleanedLines.add(line.copy(text = text, numbered = numbered))
        }
        val artistFirst = allowPairing && looksLikeArtistFirst(cleanedLines)
        val entries: List<Entry> = if (!allowPairing) {
            cleanedLines.map { parseSingleLine(it) }
        } else {
            groupAndParse(cleanedLines, imageWidth, imageHeight, artistFirst)
        }

        // The bottom "now playing" bar of a playlist app is usually one row with a slightly
        // smaller title sitting in the bottom band. Drop trailing entries that match it.
        val mutable = entries.toMutableList()
        if (imageHeight > 0f && imageWidth > 0f && mutable.size >= 2) {
            val typicalTitle = typicalTitleHeight(mutable)
            while (mutable.size >= 2) {
                val last = mutable.last()
                val centerY = (last.line.top + last.line.bottom) / 2f
                val bottomBand = bottomBand(imageWidth, imageHeight)
                val inBottomBand = centerY > imageHeight - bottomBand
                val smaller = typicalTitle > 0f && last.line.height < typicalTitle * 0.86f
                val chromeLike = last.singleLine &&
                    (last.artist.isBlank() || centerY > imageHeight - bottomBand * 0.75f)
                if (inBottomBand && (smaller || chromeLike)) {
                    mutable.removeAt(mutable.size - 1)
                } else {
                    break
                }
            }
        }

        // OCR can drop the title of one row (e.g. an unusual script) and leave only its
        // smaller artist line. Such a stray line must not become a song by itself.
        val typicalTitleHeight = typicalTitleHeight(mutable)
        val knownArtists = mutable.map { normalize(clean(it.artist)) }
            .filter { it.length >= 2 }.toSet()
        val unique = mutableListOf<ParsedTrack>()
        val seen = HashSet<String>()
        for (entry in mutable) {
            val cleaned = cleanTitle(entry.title)
            val title = if (imageHeight > 0f) repairRepeatedText(cleaned, entry.artist) else cleaned
            if (title.isEmpty()) continue
            if (imageHeight > 0 && entry.singleLine && entry.artist.isBlank() &&
                entries.size >= 3 && Patterns.creditBadge.containsMatchIn(entry.rawText.trim()) &&
                entry.line.height <= typicalTitleHeight && entry === mutable.first()
            ) continue
            var artist = trailingDuration.replace(clean(entry.artist), "").trimEnd('、', ',', '，', ' ', '•', '·')
            if (isBadgeOnlyArtist(artist)) artist = ""
            var album = trailingDuration.replace(clean(entry.album), "").trimEnd('、', ',', '，', ' ')
            if (album.isNotEmpty() && normalize(album) == normalize(title)) album = ""
            if (album.length == 1 && album[0].isLetter()) album = ""
            // Garbled album that is just the artist with a stray leading digit ("3ラムジ").
            if (album.isNotEmpty() && artist.isNotEmpty()) {
                val cleanedAlbum = album.dropWhile { it.isDigit() || it in "|｜·•.,，:：-–— " }
                if (cleanedAlbum.isNotEmpty() && normalize(cleanedAlbum) == normalize(artist)) album = ""
            }
            // "MY LITTLE LOVER Hello,Again": artist line ends with a repeat of the title.
            if (album.isBlank() && artist.isNotEmpty() && title.isNotEmpty()) {
                stripTitleSuffix(artist, title)?.let { if (it.isNotBlank()) artist = it }
            }
            if (artist.isNotEmpty() && title.isNotEmpty()) artist = tidyArtist(artist, title)
            // A lone time-like line is a stray duration (e.g. a column that moved), not a song.
            if (artist.isEmpty() && album.isEmpty() && timeOnly.matches(title)) continue
            if (entries.size > 1 && typicalTitleHeight > 0f && artist.isEmpty() && album.isEmpty() &&
                !separatorRegex.containsMatchIn(entry.rawText) &&
                entry.line.height < typicalTitleHeight * 0.78f
            ) {
                continue
            }
            // OCR lost a rare title and left only the smaller "Artist - Album" line of that
            // row (e.g. "國林宥嘉-感官/世界"); drop it when the left part is a known artist
            // of another song on the same page.
            if (entry.singleLine && typicalTitleHeight > 0f &&
                entry.line.height < typicalTitleHeight * 0.85f &&
                lastSeparator(clean(entry.rawText)) != null &&
                entry.title.any { isHan(it) } &&
                knownArtists.any { known -> normalize(entry.title).let { it.endsWith(known) && it.length > known.length } }
            ) {
                continue
            }
            val key = normalize(title) + "|" + normalize(artist)
            if (!seen.add(key)) continue
            val score = (entry.confidence * (1f / 0.75f)).coerceIn(0f, 1f)
            unique.add(
                ParsedTrack(
                    title = title,
                    artist = artist,
                    album = album,
                    rawText = entry.rawText,
                    confidence = score,
                ),
            )
            if (unique.size >= MaxTracks) break
        }
        val lowConfidence = unique.size < 2 && unique.none { separatorRegex.containsMatchIn(it.rawText) }
        return ParseResult(tracks = unique, lowConfidence = lowConfidence)
    }

    private fun bottomBand(imageWidth: Float, imageHeight: Float): Float {
        if (imageWidth <= 0f || imageHeight <= 0f) return 0f
        val tall = imageHeight > imageWidth * 3.0f
        return if (tall) imageWidth * 0.22f else imageHeight * 0.15f
    }

    private data class TextLine(
        val text: String,
        val raw: String,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val height: Float,
        val confidence: Float,
        val numbered: Boolean = false,
    )

    private class Entry(
        val line: TextLine,
        val title: String,
        var artist: String,
        var album: String,
        val rawText: String,
        val confidence: Float = line.confidence,
        val singleLine: Boolean = false,
    ) {
        var lastLine: TextLine = line
    }

    private fun typicalTitleHeight(entries: List<Entry>): Float {
        val heights = entries
            .filter { it.artist.isNotBlank() || it.album.isNotBlank() || !it.singleLine }
            .map { it.line.height }
            .sorted()
        return if (heights.isEmpty()) 0f else heights[heights.size / 2]
    }

    /**
     * Drops UI chrome (page title, bottom tabs), cover-art text in the left gutter and
     * left-column OCR noise before lines are clustered.
     */
    private fun prepareBlocks(rawBlocks: List<OcrBlock>, imageWidth: Float, imageHeight: Float): List<OcrBlock> {
        // OCR occasionally emits the same glyph box twice ("天天" / "天天" at the same spot).
        val blocks = ArrayList<OcrBlock>(rawBlocks.size)
        val seenTexts = HashMap<String, MutableList<OcrBlock>>()
        for (raw in rawBlocks) {
            // A separated square quality icon can look like 園. Do not strip genuine names.
            val b = if (raw.text.startsWith('園') && raw.symbols.size >= 2 &&
                raw.symbols[0].text == "園" && raw.symbols[1].left - raw.symbols[0].right >
                (raw.bottom - raw.top) * 0.4f && '-' in raw.text
            ) raw.copy(text = raw.text.drop(1).trimStart(), symbols = raw.symbols.drop(1)) else raw
            val key = clean(b.text).trim()
            if (key.isEmpty()) continue
            val near = seenTexts[key]
            val duplicate = near != null && near.any { prev ->
                abs(prev.left - b.left) < max(4f, imageWidth * 0.01f) &&
                    abs(prev.top - b.top) < max(4f, (b.bottom - b.top) * 0.5f) &&
                    abs(prev.right - b.right) < max(8f, imageWidth * 0.02f)
            }
            if (duplicate) continue
            if (near == null) seenTexts[key] = mutableListOf(b) else near.add(b)
            blocks.add(b)
        }
        fun passes(block: OcrBlock): Boolean {
            val text = block.text.trim()
            if (text.isEmpty()) return false
            if (symbolsOnly.matches(text)) return false
            if (pureIndex.matches(text)) {
                // "17" can be a real song title. Keep a bare number only when it sits in
                // the title column and is followed tightly by a secondary line of its row.
                val inTitleColumn = imageWidth > 0f &&
                    block.left >= imageWidth * 0.10f && block.left <= imageWidth * 0.55f
                val h = (block.bottom - block.top).coerceAtLeast(1f)
                val followedBySecondary = inTitleColumn && blocks.any { other ->
                    other !== block &&
                        other.top >= block.bottom - h * 0.25f && other.top <= block.bottom + h * 0.95f &&
                        abs(other.left - block.left) <= imageWidth * 0.05f &&
                        (other.bottom - other.top) <= h * 1.05f &&
                        !isNoise(clean(other.text)) && !pureIndex.matches(clean(other.text).trim())
                }
                if (!followedBySecondary) return false
            }
            if (swipeHint.containsMatchIn(text)) return false
            if (Patterns.tinyTilde.matches(text)) return false
            if (timeOnly.matches(text) && (imageWidth <= 0f || block.left > imageWidth * 0.55f)) {
                return false
            }
            // Right-hand row metadata: "3:59", "2:41 &", "04:21" (OCR often keeps a stray
            // symbol after the duration).
            if (imageWidth > 0f && block.left > imageWidth * 0.55f && rightMetaTime.matches(text)) {
                return false
            }
            // Right-hand column of metadata (duration, play count, letter index, menu dots).
            if (imageWidth > 0f && block.left > imageWidth * 0.86f) {
                if (text.length <= 3 || playCount.matches(text) || timeOnly.matches(text)) {
                    return false
                }
            }
            // Right-side action icons / floating badges read as short Latin noise ("TN", "aN").
            if (imageWidth > 0f && block.left > imageWidth * 0.72f) {
                val compact = text.filter { it.isLetterOrDigit() }
                if (compact.isEmpty() || (compact.length <= 4 && compact.all { it.code < 128 })) {
                    return false
                }
            }
            if (imageWidth > 0f && imageHeight > 0f) {
                val cy = (block.top + block.bottom) / 2f
                // Floating shuffle / count pill over the cover ("は691", "691", "¢ 46").
                if (cy < imageHeight * 0.17f && block.left < imageWidth * 0.6f &&
                    Patterns.indexLabel.matches(text)
                ) {
                    return false
                }
                // An orphan "Artist-Title" line peeking under a blurred header where the
                // title line itself was occluded ("国蔡徐坤-Deadman").
                if (cy < imageHeight * 0.13f &&
                    Patterns.spuriousCoverPrefix.containsMatchIn(text)
                ) {
                    return false
                }
            }
            val trimmedLabel = text.trimStart('|', '｜', '·', '•', ' ').trim()
            val markerLabel = trimmedLabel.trim { !it.isLetterOrDigit() }.trim()
            // Single letters alongside a full text block are usually badge fragments.
            if (Patterns.latinLetter.matches(text) && blocks.any { other ->
                    other !== block && other.text.length > 1 &&
                        abs((other.top + other.bottom) - (block.top + block.bottom)) <
                        max(block.height(), other.height()) * 0.7f
                }
            ) return false
            if (isNoise(text) && !Patterns.shortNumber.matches(text) && !possibleTitle(text) &&
                !playAllLine.matches(trimmedLabel) && !listMarker.matches(trimmedLabel) &&
                !playAllLine.matches(markerLabel) && !(playAllMarker.containsMatchIn(markerLabel) && markerLabel.length <= 24)
            ) {
                return false
            }
            if (imageHeight > 0f && imageWidth > 0f) {
                val centerY = (block.top + block.bottom) / 2f
                val bottomBand = if (imageHeight > imageWidth * 3.0f) {
                    imageWidth * 0.22f
                } else {
                    min(imageHeight * 0.075f, imageWidth * 0.20f)
                }
                if (centerY > imageHeight - bottomBand) {
                    // The mini player + navigation bar sit at the bottom of the screen.
                    // Song rows sitting in a cropped screenshot's bottom band are judged later at
                    // entry level (see bottom-band entry cleanup), so only chrome labels are
                    // dropped here; the very bottom strip is handled by the rescue pass below.
                    val text2 = clean(text)
                    if (isNavLabel(text2)) return false
                }
            }
            return true
        }

        val passed = BooleanArray(blocks.size) { passes(blocks[it]) }
        val keep = passed.copyOf()
        if (imageHeight > 0f && imageWidth > 0f) {
            val bottomBand = if (imageHeight > imageWidth * 3.0f) {
                imageWidth * 0.22f
            } else {
                min(imageHeight * 0.075f, imageWidth * 0.20f)
            }
            val stripY = imageHeight - bottomBand * 0.75f
            fun centerOf(block: OcrBlock) = (block.top + block.bottom) / 2f
            fun blockHeight(block: OcrBlock) = block.bottom - block.top
            // Blocks in the very bottom strip are normally the mini player / nav bar. Rescue
            // real song rows that a cropped screenshot pushed into that strip:
            //  - an artist line sitting right under its title (title above the strip), or
            //  - a title that continues the list's row rhythm and has an artist line below.
            val stripIndices = blocks.indices
                .filter { keep[it] && centerOf(blocks[it]) > stripY }
                .sortedBy { blocks[it].top }
            for (i in stripIndices) keep[i] = false
            for (i in stripIndices) {
                val block = blocks[i]
                if (isNavLabel(clean(block.text))) continue
                var rescued = false
                // Paired with an already-kept block directly above (title -> artist line).
                for (j in blocks.indices) {
                    if (j == i || !keep[j]) continue
                    val other = blocks[j]
                    if (other.top >= block.top) continue
                    val gap = block.top - other.bottom
                    if (gap < -blockHeight(block) * 0.15f || gap > blockHeight(block) * 0.65f) continue
                    if (abs(other.left - block.left) > imageWidth * 0.25f) continue
                    // The line above must be a full-height row title, not the smaller title
                    // of a mini-player bar.
                    val anchorPeers = blocks.indices.filter { k ->
                        k != j && keep[k] && centerOf(blocks[k]) < stripY &&
                            abs(blocks[k].left - other.left) <= imageWidth * 0.06f &&
                            blockHeight(blocks[k]) >= blockHeight(other) * 0.6f &&
                            blockHeight(blocks[k]) <= blockHeight(other) * 1.6f
                    }.map { blockHeight(blocks[it]) }.sorted()
                    if (anchorPeers.isNotEmpty()) {
                        val peerMedian = anchorPeers[anchorPeers.size / 2]
                        if (blockHeight(other) < peerMedian * 0.8f) continue
                    }
                    rescued = true
                    break
                }
                // A title line with its own secondary line right below and matching row pitch.
                if (!rescued) {
                    val hasBelow = blocks.indices.any { j ->
                        if (j == i || !passed[j]) return@any false
                        val other = blocks[j]
                        val gap = other.top - block.bottom
                        gap >= -blockHeight(block) * 0.15f && gap <= blockHeight(block) * 0.65f &&
                            other.top > block.top &&
                            abs(other.left - block.left) <= imageWidth * 0.25f &&
                            blockHeight(other) <= blockHeight(block) * 1.05f
                    }
                    if (hasBelow) {
                        // Peers must themselves be title rows (a title with its own secondary
                        // line right below), not artist lines sitting between rows.
                        val peers = blocks.indices.filter { j ->
                            j != i && keep[j] && centerOf(blocks[j]) < stripY &&
                                abs(blocks[j].left - block.left) <= imageWidth * 0.06f &&
                                blockHeight(blocks[j]) >= blockHeight(block) * 0.7f &&
                                blockHeight(blocks[j]) <= blockHeight(block) * 1.4f &&
                                blocks.indices.any { k ->
                                    k != j && passed[k] &&
                                        blocks[k].top > blocks[j].top &&
                                        blocks[k].top - blocks[j].bottom in
                                        -blockHeight(blocks[j]) * 0.15f..blockHeight(blocks[j]) * 0.65f &&
                                        blockHeight(blocks[k]) <= blockHeight(blocks[j]) * 1.05f &&
                                        abs(blocks[k].left - blocks[j].left) <= imageWidth * 0.25f
                                }
                        }.map { blocks[it] }.sortedBy { it.top }
                        if (peers.size >= 2) {
                            val tops = peers.map { it.top }
                            val diffs = tops.zipWithNext { a, b -> b - a }
                                .filter { it >= blockHeight(block) * 1.0f && it <= blockHeight(block) * 5.0f }
                                .sorted()
                            if (diffs.isNotEmpty()) {
                                val typical = diffs[diffs.size / 2]
                                val fromLast = block.top - tops.last()
                                if (fromLast >= typical * 0.75f && fromLast <= typical * 1.35f) {
                                    rescued = true
                                }
                            }
                        }
                    }
                }
                if (rescued) keep[i] = true
            }
        }
        val candidates = blocks.filterIndexed { index, _ -> keep[index] }
        if (candidates.isEmpty()) return emptyList()
        val mainLeft = estimateMainColumn(candidates, imageWidth)
        val columnTolerance = if (imageWidth > 0f) imageWidth * 0.04f else 0f
        val result = ArrayList<OcrBlock>(candidates.size)
        for (block in candidates) {
            if (isTopChrome(block, mainLeft, imageWidth, imageHeight)) continue
            val label = clean(block.text).trimStart('|', '｜', '·', '•', ' ').trim()
            val markerRow = listMarker.matches(label) || playAllLine.matches(label)
            val trimmed = if (!markerRow && columnTolerance > 0f && block.left < mainLeft - columnTolerance) {
                trimLeftGutter(block, mainLeft)
            } else {
                block
            } ?: continue
            result.add(trimmed)
        }
        return result
    }

    private fun isNavLabel(text: String): Boolean {
        val compact = text.replace(" ", "").lowercase().trim('+', '·', '•', ':', '：')
        return compact in setOf(
            "首页", "搜索", "我的", "音乐", "资料库", "你的媒体库", "浏览", "广播", "播放列表",
            "历史", "发现", "推荐", "home", "search", "library", "browse", "settings", "history",
            "ホーム", "検索", "マイ音楽", "ライブラリ", "プレイリスト", "ランキング",
            "홈", "검색", "라이브러리", "보관함", "내음악", "플레이리스트", "차트",
        ) || compact.endsWith("音乐") && compact.length <= 4
    }

    /**
     * Left edge of the main text column: the leftmost dense cluster of block left edges
     * (usually the song-title column), ignoring tiny cover-art / gutter blocks on the far left.
     * Picking the leftmost strong column keeps the title column from being trimmed away when
     * the artist column is longer and therefore heavier by character count.
     */
    private fun estimateMainColumn(blocks: List<OcrBlock>, imageWidth: Float): Float {
        if (blocks.isEmpty()) return 0f
        val heights = blocks.map { (it.bottom - it.top).coerceAtLeast(1f) }.sorted()
        val minHeight = heights[heights.size / 2] * 0.85f
        val usable = blocks.filter { block ->
            val text = block.text.trim()
            (block.bottom - block.top) >= minHeight &&
                text.length > 1 && text.count { it.isLetterOrDigit() } >= 2 &&
                (imageWidth <= 0f || block.right - block.left <= imageWidth * 0.6f)
        }.ifEmpty { blocks }
        val sorted = usable.sortedBy { it.left }
        val window = if (imageWidth > 0f) imageWidth * 0.04f else 0f
        if (window <= 0f) return sorted[sorted.size / 2].left
        val totalWeight = sorted.sumOf { it.text.count { ch -> ch.isLetterOrDigit() }.coerceAtMost(24).toDouble() }
            .toFloat().coerceAtLeast(1f)
        var bestStart = 0
        var bestEnd = 1
        var bestWeight = -1f
        var fallbackStart = -1
        var fallbackEnd = -1
        var end = 0
        for (start in sorted.indices) {
            if (end < start) end = start
            while (end < sorted.size && sorted[end].left - sorted[start].left <= window) end++
            var weight = 0f
            for (i in start until end) {
                weight += sorted[i].text.count { ch -> ch.isLetterOrDigit() }.coerceAtMost(24)
            }
            val count = end - start
            // Return the leftmost cluster that looks like a real column (several rows or a
            // meaningful share of the page text).
            if (count >= 3 && weight >= totalWeight * 0.15f) {
                return sorted[(start + end - 1) / 2].left
            }
            if (count >= 2 && fallbackStart < 0) {
                fallbackStart = start
                fallbackEnd = end
            }
            if (weight > bestWeight) {
                bestWeight = weight
                bestStart = start
                bestEnd = end
            }
        }
        if (fallbackStart >= 0) return sorted[(fallbackStart + fallbackEnd - 1) / 2].left
        return sorted[(bestStart + bestEnd - 1) / 2].left
    }

    /**
     * First line of the repeated song-row pattern (title line + smaller secondary line below,
     * same left margin and title height across rows). Returns 0 when the screen has no clear
     * repeated rows, so nothing is cut.
     */
    private fun findListStart(lines: List<TextLine>, imageWidth: Float, imageHeight: Float): Int {
        if (lines.size < 3) return 0
        val colX = max(6f, imageWidth * 0.016f)
        val indentX = max(12f, imageWidth * 0.12f)
        data class Cand(val index: Int, val left: Float, val height: Float)
        val cands = ArrayList<Cand>()
        for (i in lines.indices) {
            val a = lines[i]
            val b = lines.getOrNull(i + 1) ?: continue
            val h = a.height.coerceAtLeast(1f)
            val gap = b.top - a.bottom
            if (gap < -h * 0.35f || gap > h * 1.5f) continue
            val delta = b.left - a.left
            if (delta > indentX || delta < -max(colX, imageWidth * 0.025f)) continue
            if (b.height > h * 1.9f) continue
            val lenA = clean(a.text).length
            val lenB = clean(b.text).length
            if (lenB > lenA * 3.2f + 8) continue
            if (lenB < lenA * 0.35f) continue
            cands.add(Cand(i, a.left, a.height))
        }
        if (cands.size < 2) return 0
        var bestStart = -1
        for (s in cands.indices) {
            val base = cands[s]
            val support = cands.drop(s + 1).count { c ->
                abs(c.left - base.left) <= colX &&
                    c.height >= base.height * 0.45f && c.height <= base.height * 1.90f
            }
            if (support >= 1) {
                bestStart = base.index
                break
            }
        }
        if (bestStart < 0) return 0
        // A single-line first row (no secondary line recognized) may sit right above the run;
        // take it in when it shares the same column and title size.
        val baseLeft = lines[bestStart].left
        val baseHeight = lines[bestStart].height
        var start = bestStart
        var guard = 0
        while (start > 0 && guard++ < 10) {
            val prev = lines[start - 1]
            val aligned = abs(prev.left - baseLeft) <= max(colX, imageWidth * 0.035f)
            val similar = prev.height >= baseHeight * 0.60f && prev.height <= baseHeight * 1.60f
            val cur = lines[start]
            val pairGap = cur.top - prev.bottom
            val prevIsTitle = pairGap >= -prev.height * 0.4f && pairGap <= prev.height * 1.6f &&
                cur.height <= prev.height * 1.6f
            if (aligned && similar &&
                (prevIsTitle || lastSeparator(clean(prev.text)) != null ||
                    pairGap <= prev.height.coerceAtLeast(1f) * 4.0f)
            ) {
                start--
            } else {
                break
            }
        }
        val top = lines[start].top
        if (imageHeight > 0f && top > imageHeight * 0.85f) return 0
        return start
    }

    private fun isTopChrome(block: OcrBlock, mainLeft: Float, imageWidth: Float, imageHeight: Float): Boolean {
        if (imageHeight <= 0f) return false
        val centerY = (block.top + block.bottom) / 2f
        val band = if (imageWidth > 0f) min(imageHeight * 0.085f, imageWidth * 0.33f) else imageHeight * 0.085f
        if (centerY >= band) return false
        val tolerance = if (imageWidth > 0f) imageWidth * 0.04f else 0f
        val offColumn = abs(block.left - mainLeft) > tolerance
        val centered = imageWidth > 0f &&
            abs((block.left + block.right) / 2f - imageWidth / 2f) <= imageWidth * 0.12f
        val text = block.text.trim()
        // A header label merged with the row scrolling under it ("歌曲aman").
        if (Patterns.playlistHeading.matches(clean(text))) {
            return true
        }
        // A short first-row title ("迷乱") sits on the same column as every other track, so
        // alignment with the main column matters more than the token length here.
        return offColumn || centered
    }

    /**
     * A block starting in the left gutter can be cover-art text that OCR merged into the
     * real row. When per-symbol boxes exist, keep only symbols in the main column.
     */
    private fun trimLeftGutter(block: OcrBlock, columnLeft: Float): OcrBlock? {
        val symbols = block.symbols
        if (symbols.isEmpty()) return null
        var dropCount = 0
        var keptFirst = false
        var left = Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        for (symbol in symbols) {
            if (symbol.text.isBlank()) continue
            val centerX = (symbol.left + symbol.right) / 2f
            if (!keptFirst && centerX < columnLeft) {
                dropCount++
                continue
            }
            keptFirst = true
            left = min(left, symbol.left)
            top = min(top, symbol.top)
            right = max(right, symbol.right)
            bottom = max(bottom, symbol.bottom)
        }
        if (!keptFirst) return null
        val text = if (dropCount > 0) dropLeadingChars(block.text, dropCount) else block.text
        if (text.isBlank()) return null
        return block.copy(
            text = text,
            left = left,
            top = top,
            right = right,
            bottom = bottom,
        )
    }

    private fun dropLeadingChars(text: String, count: Int): String {
        if (count <= 0) return text.trim()
        var remaining = count
        var index = 0
        while (index < text.length && remaining > 0) {
            if (!text[index].isWhitespace()) remaining--
            index++
        }
        return text.substring(index).trimStart()
    }

    private fun clusterLines(blocks: List<OcrBlock>): List<TextLine> {
        val cleanBlocks = blocks.filter { it.text.isNotBlank() }
        if (cleanBlocks.isEmpty()) return emptyList()
        val heights = cleanBlocks.map { (it.bottom - it.top).coerceAtLeast(1f) }.sorted()
        val medianHeight = heights[heights.size / 2]
        val threshold = medianHeight * 0.5f

        val sorted = cleanBlocks.sortedBy { (it.top + it.bottom) / 2f }
        val grouped = mutableListOf<MutableList<OcrBlock>>()
        var groupCenter = 0f
        var groupSum = 0f
        var groupCount = 0
        for (block in sorted) {
            val center = (block.top + block.bottom) / 2f
            if (grouped.isEmpty() || abs(center - groupCenter) > threshold) {
                grouped.add(mutableListOf(block))
                groupCenter = center
                groupSum = center
                groupCount = 1
            } else {
                grouped.last().add(block)
                groupSum += center
                groupCount++
                groupCenter = groupSum / groupCount
            }
        }
        return grouped.map { group ->
            val ordered = group.sortedBy { it.left }
            val median = ordered.map { it.height() }.sorted()[ordered.size / 2].coerceAtLeast(1f)
            val builder = StringBuilder()
            var previousRight = Float.NaN
            for (block in ordered) {
                if (!previousRight.isNaN()) {
                    val gap = block.left - previousRight
                    // A wide gutter between two blocks on the same row is a column break,
                    // e.g. numbered title on the left and artist on the right.
                    if (gap > median * 1.8f) {
                        builder.append(" - ")
                    } else if (gap > median * 0.4f) {
                        builder.append(' ')
                    }
                }
                builder.append(block.text.trim())
                previousRight = block.right
            }
            val text = builder.toString()
            TextLine(
                text = text,
                raw = ordered.joinToString(" ") { it.text.trim() },
                left = ordered.minOf { it.left },
                top = ordered.minOf { it.top },
                right = ordered.maxOf { it.right },
                bottom = ordered.maxOf { it.bottom },
                height = median,
                confidence = ordered.map { it.confidence }.average().toFloat(),
            )
        }.sortedBy { it.top }
    }

    private fun OcrBlock.height(): Float = (bottom - top).coerceAtLeast(1f)

    private fun clean(text: String): String {
        val sb = StringBuilder(text.length)
        var pendingSpace = false
        for (raw in text) {
            val ch = if (raw == '\u00A0') ' ' else raw
            if (ch.isWhitespace()) {
                if (sb.isNotEmpty()) pendingSpace = true
            } else {
                if (pendingSpace) {
                    sb.append(' ')
                    pendingSpace = false
                }
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    // Repair only when another token on the same song independently supplies the missing text.
    private fun repairRepeatedText(title: String, artist: String): String {
        if (" ls " in title) {
            return Patterns.confusedIs.replace(title) { match ->
                val canonical = match.groupValues[1] + " Is"
                if (title.indexOf(canonical, match.range.last + 1) >= 0) canonical else match.value
            }
        }
        if (!title.contains("ft", true) && !title.contains("feat", true)) return title
        val guest = Patterns.featuredName.find(title)?.groups?.get(1) ?: return title
        val short = guest.value
        val full = artist.split(Patterns.splitCredits).map { it.trim() }.singleOrNull { name ->
            name.length == short.length + 1 && name.first() == short.first() && name.last() == short.last() &&
                name.all(::isHan) && (1 until name.lastIndex).any { name.removeRange(it, it + 1) == short }
        } ?: return title
        return title.replaceRange(guest.range, full)
    }

    private fun cleanTitle(text: String): String {
        var t = stripTitleBadge(clean(text).trim(
            ' ', '·', '•', '-', '–', '—', '|', '｜', ':', '：', ',', '，', '.', '、',
        ))
        for (pass in 0 until 3) {
            val next = qualitySuffix.replace(t, "").trim().let { trailingGarbledBadge.replace(it, "").trim() }
            val afterBadge = trailingBadge.replace(next, "").trim()
            if (afterBadge == t) break
            t = afterBadge.trimEnd('-', '–', '—', ' ', '|', '｜')
        }
        return stripGarbledTitleTail(OcrRows.searchTitle(t).trim(
            ' ', '·', '•', '-', '–', '—', '|', '｜', ':', '：', ',', '，', '.', '、',
        ))
    }

    /**
     * Removes quality badges that OCR glued to the front of a title ("Hi-Res) Avicii",
     * "3 50 Loco", "B5010cm", "(sa) WILD"). Only unambiguous badges are touched so real
     * names such as "3 Doors Down" or "50 Cent" stay intact.
     */
    private fun stripTitleBadge(raw: String): String {
        var t = raw
        var guard = 0
        while (guard++ < 4 && t.isNotEmpty()) {
            val before = t
            val paren = Patterns.bracketedQuality.find(t)
            if (paren != null) {
                t = t.substring(paren.range.last + 1).trimStart(' ', '|', '｜', '-', '–', '—')
                continue
            }
            val token = Patterns.qualityToken.find(t)
            if (token != null) {
                t = t.substring(token.range.last + 1).trimStart(' ', '|', '｜', '-', '–', '—')
                continue
            }
            val num = Patterns.doubleNumber.find(t)
            if (num != null) {
                t = t.substring(num.range.last + 1).trimStart(' ', '|', '｜', '-', '–', '—')
                continue
            }
            val b50 = Patterns.b50.find(t)
            if (b50 != null) {
                t = t.substring(b50.range.last + 1)
                continue
            }
            t = t.trimStart('|', '｜', '·', '•', ' ')
            if (t == before) break
        }
        return t
    }

    /** Drops truncated / garbled bracket tails left by OCR ("(촘)", "(3-#tk)", "( t L", "(E"). */
    private fun stripGarbledTitleTail(raw: String): String {
        var t = raw
        var guard = 0
        val known = setOf(
            "live", "remix", "ver", "version", "feat", "ft", "edit", "mix", "demo", "cover",
            "inst", "instrumental", "acoustic", "radio", "extended", "original", "ost", "mv",
        )
        while (guard++ < 4 && t.isNotEmpty()) {
            val before = t
            val closed = Patterns.suffixClosed.find(t)
            if (closed != null) {
                val content = closed.groupValues[1].trim()
                val lower = content.lowercase()
                val isKnown = known.any { lower == it || lower.startsWith("$it.") || lower.startsWith("$it ") }
                val hangulOnly = content.length <= 2 && content.all { isHangul(it) }
                val hasHash = content.contains('#') || content.contains('|') || content.contains('｜')
                val hasLatinInCjk = content.any { isHan(it) || isHangul(it) } &&
                    content.any { it in 'A'..'Z' || it in 'a'..'z' } && content.length <= 6
                val singleLatin = content.length <= 2 && content.all { it in 'A'..'Z' || it in 'a'..'z' }
                if (!isKnown && (hangulOnly || hasHash || hasLatinInCjk || singleLatin)) {
                    t = t.substring(0, closed.range.first).trimEnd()
                    continue
                }
            }
            val unclosed = Patterns.suffixOpen.find(t)
            if (unclosed != null) {
                val content = unclosed.value.trimStart(' ', '(', '（').trim()
                if (content.all { it.isLetterOrDigit() || it == '.' || it == ' ' || it == '#' }) {
                    t = t.substring(0, unclosed.range.first).trimEnd()
                    continue
                }
            }
            if (t == before) break
        }
        return t
    }

    private fun isNoise(text: String): Boolean {
        // OCR sometimes prefixes UI labels with a divider bar ("|共7首·320次播放").
        val label = text.trim().trim('|', '｜', '·', '•', ' ').trim()
        if (label.isEmpty()) return true
        if (pureIndex.matches(label)) return true
        if (playAllLine.matches(label)) return true
        if (playCount.matches(label)) return true
        if (countSummary.matches(label)) return true
        if (countsLine.matches(label)) return true
        if (symbolsOnly.matches(label)) return true
        if (label.none { it.isLetterOrDigit() }) return true
        val compact = label.replace(" ", "").lowercase().trim('+', '·', '•', ':', '：')
        if (compact in uiWords) return true
        if (Patterns.playlistControl.matches(compact)) return true
        if (label.trim('<', '>', ' ', '「', '」').lowercase() in setOf("unknown", "music", "imusic")) return true
        if (Patterns.sectionLabel.matches(compact)) return true
        if (label.lowercase() in uiWords) return true
        if (compact.length <= 2 && compact.all { it.isDigit() }) return true
        // Status bar / network speed readouts ("下午3:41", "1.43K/s 100%", "傍晚6:23").
        if (Patterns.clockLabel.containsMatchIn(label)) return true
        if (Patterns.speedLabel.containsMatchIn(label)) return true
        if (Patterns.songCount.matches(label)) return true
        if (playAllMarker.containsMatchIn(label) && label.length <= 24) return true
        if (Patterns.playLabel.matches(label)) return true
        // Whole-line remnants of quality badges after the prefix was stripped.
        if (Patterns.qualityLabel.matches(compact)) return true
        // Playlist-card subtitle ("每日推荐 · 30首" / "甜味日音·30首"): a card title, not a song.
        if (label.length <= 24 && Patterns.countSuffix.matches(label)) return true
        // Search boxes and status-bar network readouts ("Q 搜索", "4G lll").
        if (Patterns.searchLabel.matches(label)) return true
        if (Patterns.networkLabel.matches(label)) return true
        if (Patterns.percentLabel.matches(label)) return true
        if (Patterns.apostropheNumber.matches(label)) return true
        if (Patterns.selectAll.matches(compact)) return true
        if (Patterns.emptyKorean.matches(label)) return true
        // Chart header garbage ("①09:00@召列9 c"), stray Korean badge ("소 31"), single letters.
        if (Patterns.combinedClock.matches(label)) return true
        if (Patterns.koreanCount.matches(label)) return true
        if (Patterns.latinLetter.matches(label)) return true
        if (Patterns.numberLetter.matches(label)) return true
        return false
    }

    private fun stripIndex(text: String): String? {
        val match = leadingIndex.matchEntire(text) ?: return null
        val rest = match.groupValues[2].trim()
        return rest.takeIf { it.isNotEmpty() }
    }

    // ---- row grouping ----

    /**
     * Some libraries print rows as "Artist - Title" and repeat the artist on the second line.
     * Two or more such rows mean the whole screen uses that layout.
     */
    private fun looksLikeArtistFirst(lines: List<TextLine>): Boolean {
        var repeats = 0
        for (i in lines.indices) {
            val next = lines.getOrNull(i + 1) ?: continue
            val cur = lines[i]
            val text = clean(cur.text)
            val sep = lastSeparator(text) ?: continue
            val left = normalize(cleanTitle(text.substring(0, sep.first)))
            val right = normalize(cleanTitle(stripBadges(clean(text.substring(sep.second)))))
            if (left.isEmpty() || next.top <= cur.top) continue
            if (next.top - cur.bottom > cur.height * 1.2f) continue
            val sub = normalize(stripBadges(clean(next.text)))
            if ((sub.isNotEmpty() && sub == left) || (right.isNotEmpty() && sub == right)) repeats++
        }
        return repeats >= 2
    }

    private fun groupAndParse(
        lines: List<TextLine>,
        imageWidth: Float,
        imageHeight: Float,
        artistFirst: Boolean = false,
    ): List<Entry> {
        if (lines.isEmpty()) return emptyList()
        val heights = lines.map { it.height }.sorted()
        val medianHeight = heights[heights.size / 2].coerceAtLeast(1f)
        val gapThreshold = medianHeight * 1.35f
        val entries = ArrayList<Entry>()
        var group = ArrayList<TextLine>()

        fun flush() {
            if (group.isEmpty()) return
            parseGroup(group, imageWidth, entries, artistFirst)
            group = ArrayList()
        }

        for ((lineIndex, line) in lines.withIndex()) {
            if (group.isEmpty()) {
                group.add(line)
                continue
            }
            val previous = group.last()
            val gap = line.top - previous.bottom
            val tight = gap <= gapThreshold && gap >= -medianHeight * 0.7f
            val nextText = clean(line.text).trimStart('|', '｜', '·', '•').trim()
            val nextSeparated = lastSeparator(nextText) != null
            val canJoin = when {
                !tight -> false
                // A numbered row ("2. 稻香") is always a new entry, never the artist line of
                // the previous one. Exception: a stray row-number glyph glued to a secondary
                // line ("9) Tim Bowman-Love, Joy, Peace") right under an un-separated title.
                line.numbered -> {
                    val prev = group.last()
                    val hasDash = Patterns.dash.containsMatchIn(nextText)
                    group.size == 1 &&
                        gap <= min(prev.height, line.height) * 0.45f &&
                        (nextSeparated || hasDash) && lastSeparator(clean(prev.text)) == null
                }
                // Something like "播放全部" is a UI divider, not a secondary line.
                playAllMarker.containsMatchIn(nextText) && nextText.length <= 24 -> false
                group.size == 1 -> {
                    val prevText = clean(previous.text).trimStart('|', '｜', '·', '•').trim()
                    // A lone duration line never owns the next "Title - Artist" row.
                    if (timeOnly.matches(prevText) && nextSeparated) {
                        false
                    } else {
                        val prevSeparated = lastSeparator(prevText) != null
                        val repeatedTitle = repeatsTitle(prevText, nextText)
                        val smaller = line.height <= previous.height * 0.86f
                        val badge = startsWithBadge(line.text)
                        val dotted = dotSeparator(nextText) != null
                        val close = gap <= min(previous.height, line.height) * 1.5f && nextText.length <= 48
                        val secondaryLike = repeatedTitle || ((smaller || badge || dotted || close) && nextText.length <= 48)
                        // If [line] itself is followed tightly by its own smaller subline and sits
                        // at normal row spacing below [previous], it opens a new song rather than
                        // being [previous]'s artist line (e.g. "Godzilla" / "夜的第七章" / "男:").
                        val nextNext = lines.getOrNull(lineIndex + 1)
                        val lineOwnsSubline = nextNext != null && run {
                            val gapNext = nextNext.top - line.bottom
                            val h = line.height.coerceAtLeast(1f)
                            gapNext >= -h * 0.15f && gapNext <= h * 1.15f &&
                                nextNext.height <= line.height * 0.95f &&
                                clean(nextNext.text).isNotEmpty()
                        }
                        if (lineOwnsSubline && gap > min(previous.height, line.height) * 0.78f) {
                            false
                        } else when {
                            repeatedTitle -> true
                            // A line that carries its own " - " separator is complete on its own,
                            // unless the previous row is an un-separated title (then this line is
                            // really "Artist - Album") or clearly a smaller badge-prefixed subline.
                            nextSeparated -> if (prevSeparated) {
                                badge && (smaller || line.height <= previous.height * 0.9f)
                            } else {
                                smaller || badge || dotted || close
                            }
                            prevSeparated -> secondaryLike && !nextSeparated
                            else -> secondaryLike
                        }
                    }
                }
                group.size == 2 -> canContinueThreeLines(group, line, lines.getOrNull(lineIndex + 1))
                else -> false
            }
            if (canJoin) {
                group.add(line)
            } else {
                flush()
                group.add(line)
            }
        }
        flush()
        return entries
    }

    /** Allows a third line in a row only when the title wrapped before the artist line. */
    private fun canContinueThreeLines(group: List<TextLine>, next: TextLine, nextNext: TextLine?): Boolean {
        val first = group[0]
        val second = group[1]
        // A wrapped title: the first line ends mid-sentence (open bracket / trailing dot /
        // lowercase sentence fragment) and the second line has a similar title-sized font.
        val firstTrim = first.text.trimEnd()
        val wrappedHint = hasUnclosedBracket(first.text) ||
            firstTrim.endsWith(".") ||
            (firstTrim.lastOrNull()?.isLowerCase() == true && firstTrim.contains(' ')) ||
            firstTrim.endsWith(",") || firstTrim.endsWith("，") ||
            firstTrim.endsWith("-") || firstTrim.endsWith("–") || firstTrim.endsWith("—")
        if (!wrappedHint) return false
        // If [next] itself opens a new song row (it has its own smaller secondary line right
        // below), it is not a continuation of this title.
        if (nextNext != null && looksLikeRowPair(next, nextNext)) return false
        val nextIsSecondary = startsWithBadge(next.text) || lastSeparator(clean(next.text)) != null ||
            dotSeparator(clean(next.text)) != null
        val minRatio = if (nextIsSecondary) 0.70f else 0.80f
        if (second.height < first.height * minRatio && !startsWithBadge(second.text)) return false
        return true
    }

    private fun looksLikeRowPair(a: TextLine, b: TextLine): Boolean {
        val gap = b.top - a.bottom
        val h = a.height.coerceAtLeast(1f)
        if (gap < -h * 0.4f || gap > h * 1.5f) return false
        if (abs(b.left - a.left) > max(12f, h * 5f)) return false
        if (b.height > h * 1.6f) return false
        return clean(b.text).length >= clean(a.text).length * 0.3f
    }

    private fun parseGroup(
        group: List<TextLine>,
        imageWidth: Float,
        entries: MutableList<Entry>,
        artistFirst: Boolean = false,
    ) {
        val first = group[0]
        // Numbering was stripped once in parse(). A second pass turns "01. 3 AM" into "AM".
        val titleText = clean(first.text).trimStart('|', '｜', '·', '•').trim()
        if (titleText.isEmpty()) return

        if (group.size == 1) {
            val one = parseSingleLine(first.copy(text = titleText))
            entries.add(if (artistFirst && one.artist.isNotBlank()) swapTitleArtist(one) else one)
            return
        }

        // Decide how many leading lines form the title (wrapped titles) and where the
        // artist/album line(s) begin.
        var title = titleText
        var secondaryStart = 1
        if (group.size >= 3) {
            val second = group[1]
            val third = group[2]
            val secondLooksSecondary = startsWithBadge(second.text) ||
                (second.height <= first.height * 0.84f && lastSeparator(clean(second.text)) == null &&
                    !isSeparatedTitlePart(title, second))
            val thirdLooksSecondary = startsWithBadge(third.text) ||
                third.height <= first.height * 0.88f ||
                lastSeparator(clean(third.text)) != null ||
                dotSeparator(clean(third.text)) != null
            val wrappedSecond = isWrappedTitleContinuation(title, second)
            if (thirdLooksSecondary && (wrappedSecond || !secondLooksSecondary)) {
                title = joinTitleParts(title, clean(second.text).trim())
                secondaryStart = 2
            } else if (secondLooksSecondary) {
                // title + artist + album style row: keep second as secondary.
                secondaryStart = 1
            } else if (isWrappedTitleContinuation(title, second)) {
                title = joinTitleParts(title, clean(second.text).trim())
                secondaryStart = 2
            }
        } else if (group.size == 2 && hasUnclosedBracket(title)) {
            val second = group[1]
            val secondText = clean(second.text).trim()
            if (second.height >= first.height * 0.84f && !startsWithBadge(secondText) &&
                !looksLikeArtistWithAlbum(secondText)
            ) {
                title = joinTitleParts(title, secondText)
                secondaryStart = 2
            }
        }

        // Merge any further wrapped title lines (before the secondary line).
        val secondaryLines = group.drop(secondaryStart)

        // Parse the first line as a standalone entry too: some apps print "Title - Artist"
        // on one line and put the album on the next line.
        val single = parseSingleLine(first.copy(text = title))
        title = single.title
        var artist = single.artist
        var album = single.album
        var raw = first.raw
        var confidence = first.confidence
        var lastLine = first

        if (secondaryLines.isEmpty() && artistFirst && artist.isNotBlank()) {
            val swapped = swapTitleArtist(single)
            entries.add(
                Entry(first, swapped.title, swapped.artist, "", raw, confidence, singleLine = true),
            )
            return
        }

        // Some apps print "Artist - Title" and repeat the artist on the subtitle line.
        val firstSecondary = secondaryLines.firstOrNull()?.let { stripBadges(clean(it.text)) }
        if (firstSecondary != null && single.artist.isNotBlank() &&
            (artistFirst || normalize(firstSecondary) == normalize(single.title))
        ) {
            title = single.artist
            artist = single.title
            album = ""
        }

        if (secondaryLines.isNotEmpty()) {
            if (artist.isBlank()) {
                for ((index, sec) in secondaryLines.withIndex()) {
                    val text = clean(sec.text)
                    raw += " " + sec.raw
                    confidence = (confidence + sec.confidence) / 2f
                    lastLine = sec
                    var cleaned = stripBadges(text)
                    if (cleaned.isEmpty() || isNoise(cleaned)) continue
                    stripRepeatedTitle(title, cleaned)?.let { if (it.isNotBlank()) cleaned = it }
                    val (a, al) = splitArtistAlbum(cleaned)
                    if (index == 0 || (artist.isBlank() && a.isNotBlank())) {
                        if (artist.isBlank()) {
                            artist = a
                            album = album.ifBlank { al }
                        } else if (album.isBlank()) {
                            album = al.ifBlank { a }
                        }
                    } else if (album.isBlank()) {
                        album = listOf(a, al).filter { it.isNotBlank() }.joinToString(" ")
                    }
                }
            } else {
                // Title - Artist already on the first line; the next line is usually
                // "Artist · Album" (QQ) or just the album. A structured secondary line is more
                // reliable than a dash inside the title ("Ra3 Theme - Soviet March").
                for (sec in secondaryLines) {
                    val rawText = clean(sec.text)
                    val badgePrefixed = startsWithBadge(rawText)
                    var text = stripBadges(rawText)
                    raw += " " + sec.raw
                    confidence = (confidence + sec.confidence) / 2f
                    lastLine = sec
                    if (text.isEmpty() || isNoise(text)) continue
                    val (a, al) = splitArtistAlbum(text)
                    if (al.isNotBlank() && a.isNotBlank() &&
                        (badgePrefixed || dotSeparator(text) != null) &&
                        (normalize(a) == normalize(artist) || album.isBlank())
                    ) {
                        if (normalize(a) == normalize(artist) || album.isBlank()) {
                            // Prefer the structured line only when the title dash split looks
                            // like a dash inside a title ("Soviet March - Reprise") or when the
                            // secondary line explicitly repeats the artist.
                            if (normalize(a) == normalize(artist) || singleDashTitle(title)) {
                                artist = a
                                album = al
                                continue
                            }
                        }
                    }
                    if (album.isBlank()) {
                        if (normalize(text) == normalize(artist) || normalize(text) == normalize(title)) {
                            continue
                        }
                        if (al.isNotBlank() && normalize(a) == normalize(artist)) {
                            album = al
                        } else if (al.isNotBlank() && normalize(a).isNotEmpty() &&
                            normalize(artist).contains(normalize(a))
                        ) {
                            album = al
                        } else {
                            album = text
                        }
                    }
                }
            }
        }

        if (title.isEmpty()) return
        entries.add(
            Entry(
                line = first,
                title = title,
                artist = artist.trim(),
                album = album.trim(),
                rawText = raw,
                confidence = confidence,
                singleLine = false,
            ).also { it.lastLine = lastLine },
        )
    }

    private fun swapTitleArtist(entry: Entry): Entry = Entry(
        line = entry.line,
        title = entry.artist,
        artist = entry.title,
        album = entry.album,
        rawText = entry.rawText,
        confidence = entry.confidence,
        singleLine = entry.singleLine,
    )

    private fun parseSingleLine(line: TextLine): Entry {
        val text = clean(line.text).trimStart('|', '｜', '·', '•').trim()
        val match = lastSeparator(text)
        if (match != null) {
            val left = clean(text.substring(0, match.first))
            val rightRaw = clean(text.substring(match.second))
            val rightStripped = stripBadges(rightRaw)
            if (timeOnly.matches(rightRaw) || playCount.matches(rightRaw) || pureIndex.matches(rightRaw) ||
                rightStripped.isEmpty() || isNoise(rightStripped)
            ) {
                return Entry(line, cleanTitle(left), "", "", line.raw, singleLine = true)
            }
            val (artist, album) = splitArtistAlbum(rightStripped)
            return Entry(line, cleanTitle(left), artist, album, line.raw, singleLine = true)
        }
        return Entry(line, text, "", "", line.raw, singleLine = true)
    }

    /** Title such as "Soviet March - Reprise": one spaced dash with a single-word suffix. */
    private fun singleDashTitle(title: String): Boolean {
        val t = clean(title)
        val idx = t.indexOf(" - ")
        if (idx <= 0 || t.indexOf(" - ", idx + 3) >= 0) return false
        val suffix = t.substring(idx + 3).trim()
        return suffix.isNotEmpty() && !suffix.contains(' ') && suffix.length <= 14
    }

    private fun joinTitleParts(left: String, right: String): String {
        if (left.isEmpty()) return right
        if (right.isEmpty()) return left
        val last = left.last()
        val first = right.first()
        val latinBoundary = ((last.isLetterOrDigit() || last == '.' || last == '!' || last == '?' || last == ',') &&
            last.code < 128) && (first.isLetterOrDigit() && first.code < 128)
        return if (latinBoundary) "$left $right" else left + right
    }

    private fun hasUnclosedBracket(text: String): Boolean {
        var round = 0
        var square = 0
        var curly = 0
        var cjk = 0
        for (ch in text) {
            when (ch) {
                '(', '（' -> round++
                ')', '）' -> if (round > 0) round--
                '[', '【', '《' -> if (ch == '[') square++ else cjk++
                ']' -> if (square > 0) square--
                '】', '》' -> if (cjk > 0) cjk--
                '{' -> curly++
                '}' -> if (curly > 0) curly--
            }
        }
        return round > 0 || square > 0 || curly > 0 || cjk > 0
    }

    private fun looksLikeArtistWithAlbum(text: String): Boolean {
        val t = clean(text)
        return lastSeparator(t) != null || dotSeparator(t) != null
    }

    private fun isSeparatedTitlePart(title: String, second: TextLine): Boolean {
        return hasUnclosedBracket(title)
    }

    private fun isWrappedTitleContinuation(title: String, second: TextLine): Boolean {
        val t = clean(second.text)
        if (t.isEmpty() || startsWithBadge(t)) return false
        if (t.startsWith("-") || t.startsWith("–") || t.startsWith("—")) return false
        val trimmedTitle = title.trimEnd()
        if (trimmedTitle.endsWith(".") ||
            (trimmedTitle.lastOrNull()?.isLowerCase() == true && trimmedTitle.contains(' '))
        ) return true
        return hasUnclosedBracket(title) && second.height >= 0.80f
    }

    // ---- badge / separator helpers ----

    private fun startsWithBadge(raw: String): Boolean {
        val t = clean(raw).trimStart('|', '｜', '·', '•', '[', '(', '（', '【', ' ').trim()
        return stripBadges(clean(raw)) != t
    }

    /**
     * Removes quality / VIP / MV badges (and the OCR noise they turn into) from the start of
     * a secondary line, e.g. "HR Atomic Drum Assembly" -> "Atomic Drum Assembly",
     * "[SQ] 周杰伦", "国赵雷", "50Eminem" -> "Eminem".
     */
    private fun stripBadges(raw: String): String {
        var t = clean(raw).trim().trim('|', '｜', ':', '：', ';', '；', ',', '，', '。', '、', '·', '•', ' ', '"', '“', '”', '\'')
        var guard = 0
        var stripped = false
        while (guard++ < 6 && t.isNotEmpty()) {
            val before = t
            // A dash left over from the title line ("- LE SSERAFIM").
            if (t.startsWith("- ") || t.startsWith("– ") || t.startsWith("— ")) {
                t = t.substring(2).trimStart()
                continue
            }
            // Bracketed short tag at the start: "[SQ]", "[超清母带]", "[P [圖清母]".
            val bracket = Patterns.bracketBadge.find(t)
            if (bracket != null) {
                val content = bracket.value.trim('[', ']', '(', ')', '（', '）', '【', '】', ' ', '[', ']')
                val isTag = content.contains("清母") || content.contains("濟") || content.contains("济") ||
                    content.contains("母带") || content.contains("母帶") || content.contains("无损") ||
                    content.contains("無損") || content.contains("臻品") || content.contains("独家") ||
                    content.contains("獨家") || content.contains("原唱") || content.contains("超清") ||
                    content.equals("mv", true) || content.equals("vip", true) ||
                    content.equals("hq", true) || content.equals("sq", true) ||
                    content.equals("hr", true) || content.equals("dsd", true) ||
                    content.equals("mp", true) || content.equals("vp", true) ||
                    content.equals("hq]", true) ||
                    Patterns.shortBadge.matches(bracket.value.trim())
                if (isTag && t.substring(bracket.range.last + 1).isNotBlank()) {
                    t = t.substring(bracket.range.last + 1).trimStart(' ', '|', '｜', '-', '–', '—', ':', '：', ']', ')', '】', '}')
                    stripped = true
                    continue
                }
            }
            // Chinese / OCR-garbled quality badge inside the first characters.
            val stemRegex = Patterns.qualityStem
            val head = t.take(12)
            val stem = stemRegex.find(head)
            if (stem != null && stem.range.first <= 5) {
                var index = stem.range.last + 1
                val stemText = stem.value
                if (!stemText.endsWith("带") && !stemText.endsWith("帶") &&
                    index < t.length && t[index] in "明洞期需册带帶等母清"
                ) {
                    index++
                }
                while (index < t.length && t[index] in "])）】|｜:：") index++
                val rest = t.substring(index).trimStart(' ', '|', '｜', '-', '–', '—', ':', '：', ']', ')', '】', '}')
                if (rest.isNotEmpty() && rest != t) {
                    t = rest
                    continue
                }
            }
            // Korean-model garbles of the "独家 SQ" badge: "3 50 Loco", "23 0 N.Flying",
            // "AR 50 HIGHLIGHT", "R S0 BTS", "B5010cm".
            val numBadge = Patterns.numericPair.find(t)
            if (numBadge != null) {
                val rest = t.substring(numBadge.range.last + 1).trimStart(' ', '|', '｜', '-', '–', '—')
                if (rest.isNotEmpty() && rest != t) {
                    t = rest
                    stripped = true
                    continue
                }
            }
            val b50 = Patterns.b50.find(t)
            if (b50 != null) {
                val rest = t.substring(b50.range.last + 1).trimStart(' ', '|', '｜', '-', '–', '—')
                if (rest.isNotEmpty() && rest != t) {
                    t = rest
                    continue
                }
            }
            // Unclosed parenthesised badge: "(HQ Snail's House".
            val parenBadge = Patterns.openBadge.find(t)
            if (parenBadge != null) {
                val rest = t.substring(parenBadge.range.last + 1).trimStart(' ', '|', '｜', '-', '–', '—')
                if (rest.isNotEmpty() && rest != t) {
                    t = rest
                    stripped = true
                    continue
                }
            }
            // Japanese-model badge noise: "HO] Yunomi" (HQ), "Ea] Yunomi" (SQ),
            // "VP小松未歩", "VE西野加奈", "E家米津玄師", "H-Res Kalafina", "EHO天門".
            val garbled = Patterns.brokenBadge.find(t)
            if (garbled != null) {
                val token = garbled.value.trim('[', ']', ')', '）', '】', '|', ' ')
                val rest = t.substring(garbled.range.last + 1)
                    .trimStart(' ', '|', '｜', '-', '–', '—', ':', '：', ']', ')', '】')
                // Only strip when it really looks like a badge: token followed by a space or
                // directly glued to kana/kanji, never a normal word like "Honey" or "Hound".
                val next = t.getOrNull(garbled.range.last + 1)
                val spacedOrClosed = garbled.value.any { it.isWhitespace() || it == ']' || it == ')' || it == '）' || it == '】' }
                val looksBadge = spacedOrClosed || next == null || next.code >= 0x3040 ||
                    token.endsWith("Res") || token.endsWith("-Res")
                if (looksBadge && rest.isNotEmpty() && rest != t) {
                    t = rest
                    stripped = true
                    continue
                }
            }
            // A single uppercase badge letter glued to a CJK name ("E清学期" -> "清学期").
            val gluedLetter = Patterns.leadingLetter.find(t)
            if (gluedLetter != null && t.length > 1) {
                val rest = t.substring(1).trimStart(' ', '|', '｜')
                if (rest.isNotEmpty()) {
                    t = rest
                    continue
                }
            }
            // "の花江夏樹" / "の小田和正": a stray kana icon before a kanji name.
            val kanaIcon = Patterns.kanaIcon.find(t)
            if (kanaIcon != null && t.length > 1) {
                val rest = t.substring(1).trimStart(' ', '|', '｜')
                if (rest.isNotEmpty()) {
                    t = rest
                    continue
                }
            }
            // "回 Goose house": icon glyph + space + Latin name.
            val iconSpaced = Patterns.spacedIcon.find(t)
            if (iconSpaced != null) {
                val rest = t.substring(iconSpaced.range.last + 1).trimStart()
                if (rest.isNotEmpty()) {
                    t = rest
                    continue
                }
            }
            // QQ Music's "蝰蛇全景" sound-effect badge, usually garbled by OCR ("蜂蛇全景",
            // "蝗蛇全景", "建蛇全景", "C蝗蛇全景", "VIP 建蛇全景").
            val snakeBadge = Patterns.snakeBadge.find(t)
            if (snakeBadge != null) {
                val rest = t.substring(0, snakeBadge.range.first)
                    .trimEnd(' ', '凸', '●', '•', '·', '、', ',', '，')
                if (rest.isNotEmpty()) {
                    t = rest
                    stripped = true
                    continue
                }
            }
            // Trailing quality badges on artist lines ("前野智昭 VIP HO", "花澤香菜 H-Res").
            val trailing = Patterns.trailingQuality.find(t)
            if (trailing != null) {
                val rest = t.substring(0, trailing.range.first).trimEnd(' ', '、', ',', '，')
                if (rest.isNotEmpty()) {
                    t = rest
                    continue
                }
            }
            // A lowercase v left by a badge before a CJK name ("v林俊杰").
            val vIcon = Patterns.vIcon.find(t)
            if (vIcon != null && t.length > 1) {
                val rest = t.substring(vIcon.range.last + 1).trimStart(' ', '|', '｜')
                if (rest.isNotEmpty()) {
                    t = rest
                    continue
                }
            }
            // Leading CJK glyphs that are really a mis-read icon/badge ("国赵雷", "國mizuki").
            val cjkIcon = Patterns.cjkIcon.find(t)
            if (cjkIcon != null && cjkIcon.range.last + 1 < t.length &&
                t[cjkIcon.range.last + 1].let { it.isLetterOrDigit() || it.code > 127 }
            ) {
                val rest = t.substring(cjkIcon.range.last + 1).trimStart(' ', '|', '｜')
                if (rest.isNotEmpty() && rest != t) {
                    t = rest
                    continue
                }
            }
            // Short Latin OCR tokens for badges ("HR ", "s0 ", "Ha)", "VP] ", "50Eminem").
            // Never single letters, and numeric tokens must be glued to a following letter
            // so real names like "Era", "HIM", "3 Doors Down" or "500 Miles" stay intact.
            val latinTag = Patterns.latinBadge.find(t) ?: Patterns.spacedLatinBadge.find(t)
            val numericTag = Patterns.numericBadge.find(t)
            val spacedTag = Patterns.spacedBadge.find(t)
            val tag = latinTag ?: numericTag ?: spacedTag
            if (tag != null && tag.value.isNotEmpty()) {
                val rest = t.substring(tag.range.last + 1)
                    .trimStart(' ', '|', '｜', '-', '–', '—', ':', '：', ']', ')', '】')
                if (rest.isNotEmpty() && rest != t) {
                    t = rest
                    stripped = true
                    continue
                }
            }
            // A lone digit left by a badge ("sa 3 Troye Sivan" -> "3 Troye Sivan").
            if (stripped) {
                val digitTag = Patterns.digitBadge.find(t)
                if (digitTag != null) {
                    val rest = t.substring(digitTag.range.last + 1).trimStart(' ', '|', '｜')
                    if (rest.isNotEmpty()) {
                        t = rest
                        continue
                    }
                }
            }
            // Icon glyph + OCR garbage glued to a CJK name ("●o8窦唯").
            val iconPrefix = Patterns.iconPrefix.find(t)
            if (iconPrefix != null) {
                val rest = t.substring(iconPrefix.range.last + 1).trimStart(' ', '|', '｜')
                if (rest.isNotEmpty() && rest != t) {
                    t = rest
                    continue
                }
            }
            // Stray single leading icon characters ("0川井", "¢ ...", "9Dreamtale" glued).
            val symbolTag = Patterns.symbolTag.find(t)
            if (symbolTag != null) {
                val rest = t.substring(symbolTag.range.last + 1).trimStart(' ', '|', '｜')
                if (rest.isNotEmpty() && rest != t) {
                    t = rest
                    continue
                }
            }
            t = t.trimStart('|', '｜', '·', '•', ':', '：', ' ')
            if (t == before) break
        }
        return t.trim()
    }

    /** True when a secondary line repeats the title before " - Artist" ("海屿你-马也Crabbit"). */
    private fun repeatsTitle(titleRaw: String, secondaryRaw: String): Boolean =
        stripRepeatedTitle(titleRaw, stripBadges(secondaryRaw)) != null

    /**
     * Returns the part of [secondary] after a leading copy of [title], or null when the
     * secondary line does not start with it.
     */
    private fun stripRepeatedTitle(title: String, secondary: String): String? {
        val t = normalize(cleanTitle(title))
        if (t.isEmpty()) return null
        val idx = lastSeparator(secondary) ?: return null
        val left = normalize(cleanTitle(secondary.substring(0, idx.first)))
        if (left.isEmpty()) return null
        if (left == t || (left.length >= 3 && (t.startsWith(left) || left.startsWith(t)))) {
            val rest = clean(secondary.substring(idx.second))
                .trimStart('-', '–', '—', ':', '：', ' ', '|', '｜')
            return rest.takeIf { it.isNotBlank() }
        }
        return null
    }

    private fun isBadgeOnlyArtist(artist: String): Boolean {
        val t = clean(artist).trim()
        if (t.isEmpty()) return true
        if (Patterns.twoDigits.matches(t)) return true
        val compact = t.lowercase().trim(']', ')', '）', '】', '|', '｜')
        return compact in setOf(
            "sa", "sq", "s0", "so", "sl", "hr", "hq", "ve", "ea",
            "vp", "mv", "mp", "vip", "dsd", "flac", "ape", "hi-res", "h-res", "hires",
        )
    }

    private fun splitArtistAlbum(raw: String): Pair<String, String> {
        var text = clean(raw).trim('|', '｜', ':', '：', '"', '“', '”')
        // "公孙文 - 文哥的随录 | 原唱: 张茜": keep artist/album, drop the original-singer note.
        val noteIdx = Patterns.creditNote.find(text)?.range?.first
        if (noteIdx != null && noteIdx > 0) {
            text = text.substring(0, noteIdx).trim()
        }
        // "(서진영).요름향기" (artist inside brackets, album after the dot) and
        // "(HE9 ) Adam Salkeld" (short OCR tag in brackets before the artist).
        val leadTag = Patterns.leadingTag.find(text)
        if (leadTag != null) {
            text = leadTag.groupValues[2].trim()
        } else {
            val leadArtist = Patterns.leadingArtist.find(text)
            if (leadArtist != null) {
                val inner = leadArtist.groupValues[1].trim()
                val after = leadArtist.groupValues[2].trim()
                if (inner.isNotEmpty() && after.isNotEmpty() && !isNoise(inner)) {
                    return inner to after.trimEnd('…', '.', ' ', '-', '–', '—')
                }
            }
        }
        val match = lastSeparator(text) ?: compactAlbumSeparator(text)
        if (match != null) {
            val artist = clean(text.substring(0, match.first)).trim()
            val album = clean(text.substring(match.second)).trim().trim('·', '•', ' ', ':', '：')
            if (artist.isNotEmpty()) {
                return artist to album.trimEnd('…', '.', ' ', '-', '–', '—')
            }
        }
        val dot = dotSeparator(text)
        if (dot != null) {
            val artist = clean(text.substring(0, dot.first)).trim()
            val album = clean(text.substring(dot.second)).trim()
            if (artist.isNotEmpty() && album.isNotEmpty()) {
                return artist to album.trimEnd('…', '.', ' ', '-', '–', '—')
            }
        }
        // "iKON (아이콘)Return" / "에일리 (Ailee)쓸쓸하고..." — the separator dot was lost by
        // OCR; split right after the closing bracket that follows the artist name.
        val open = text.indexOfFirst { it == '(' || it == '（' }
        val close = text.indexOfFirst { it == ')' || it == '）' }
        if (open > 0 && close > open && close < text.length - 1) {
            val artist = clean(text.substring(0, close + 1)).trim()
            val after = clean(text.substring(close + 1)).trimStart(' ', '·', '•', '.', '-', '–', '—')
            val album = after.trimEnd('…', '.', ' ', '-', '–', '—')
            if (artist.isNotEmpty()) {
                // Only punctuation follows the bracket ("…/nicamoq (にかもきゅ)."): drop it.
                if (album.isNotEmpty()) return artist to album
                if (after.length <= 4) return artist to ""
            }
        }
        return text to ""
    }

    // Use only in the artist/album field. Leave Latin artist hyphens (Jay-Z) intact.
    private fun compactAlbumSeparator(text: String): Pair<Int, Int>? {
        val i = text.indexOf('-')
        if (i < 2 || i > text.length - 3 || i != text.lastIndexOf('-')) return null
        val left = text[i - 1]
        val right = text[i + 1]
        if (isHan(left) && right.isLetter() && right.code < 128 ||
            isKana(left) && isKana(right) && i >= 3 && text.length - i >= 4
        ) return i to i + 1
        return null
    }

    private fun dotSeparator(text: String): Pair<Int, Int>? {
        val index = text.indexOfFirst { it == '·' || it == '•' || it == '・' }
        if (index <= 0 || index >= text.length - 1) return null
        return index to index + 1
    }

    /** Index where the last top-level separator starts and where its text after it starts. */
    private fun lastSeparator(text: String): Pair<Int, Int>? {
        var depth = 0
        var sepStart = -1
        var sepEnd = -1
        val length = text.length
        var index = 0
        while (index < length) {
            val ch = text[index]
            when {
                ch == '(' || ch == '（' || ch == '[' || ch == '【' || ch == '{' || ch == '《' -> depth++
                ch == ')' || ch == '）' || ch == ']' || ch == '】' || ch == '}' || ch == '》' ->
                    if (depth > 0) depth--
                depth == 0 && ch == '｜' -> {
                    sepStart = index
                    sepEnd = index + 1
                }
                depth == 0 && ch == '|' && index > 0 && index < length - 1 &&
                    (text[index - 1].isWhitespace() || text[index + 1].isWhitespace()) -> {
                    var start = index
                    var end = index + 1
                    while (start > 0 && text[start - 1].isWhitespace()) start--
                    while (end < length && text[end].isWhitespace()) end++
                    sepStart = start
                    sepEnd = end
                }
                depth == 0 && index > 0 && index < length - 1 && isDashSeparator(text, index) -> {
                    var start = index
                    var end = index + 1
                    while (start > 0 && text[start - 1].isWhitespace()) start--
                    while (end < length && text[end].isWhitespace()) end++
                    sepStart = start
                    sepEnd = end
                }
            }
            index++
        }
        if (sepStart < 0) return null
        val before = text.substring(0, sepStart)
        val after = text.substring(sepEnd)
        if (before.isBlank() || after.isBlank()) return null
        // "HIDDEN SIDE -Daedalus-": a closing dash after a single token is part of the
        // title, not an artist separator.
        val afterTrim = after.trim()
        if (afterTrim.endsWith("-") && !afterTrim.contains(' ')) return null
        // "単色秋夢-日文版(...)": a version suffix belongs to the title, not the artist.
        if (Patterns.versionLabel.containsMatchIn(afterTrim)) {
            return null
        }
        return sepStart to sepEnd
    }

    private fun isDashSeparator(text: String, index: Int): Boolean {
        val ch = text[index]
        if (ch != '-' && ch != '–' && ch != '—' && ch != 'ー') return false
        val left = text[index - 1]
        val right = text[index + 1]
        // OCR often reads " - " as the prolonged sound mark between Latin names
        // ("Richie Kotzenー Get Up"); inside kana words it is not a separator.
        if (ch == 'ー') {
            // "Richie Kotzenー Get Up" / "Atomic Drum AssemblyーAt…" / "Serge Pavkin ーSunset":
            // only a dash when the character before it is a Latin word.
            var li = index - 1
            while (li >= 0 && text[li].isWhitespace()) li--
            val before = if (li >= 0) text[li] else return false
            return before.code < 128 && before.isLetterOrDigit()
        }
        if (ch == '–' || ch == '—') return true
        // ASCII hyphen: spaced ("Title - Artist") or between CJK ("周杰伦-叶惠美" after OCR
        // dropped the spaces). A hyphen inside a Latin name ("Jay-Z") is not a separator.
        // "HEART'sKISS -アイ ..." (space before, kana glued after) is a title hyphen.
        if (left.isWhitespace() && !right.isWhitespace() && isKana(right)) return false
        if (left.isWhitespace() || right.isWhitespace()) return true
        if (ch == '-' && left == '-' || right == '-') return false
        // Unspaced hyphen: only between two Han characters ("周杰伦-叶惠美"); a hyphen
        // between Latin and kana ("HEART'sKISS-アイ ...") belongs to the Japanese title.
        return (isHan(left) && isHan(right)) || (isHangul(left) && isHangul(right))
    }

    private fun isKana(ch: Char): Boolean {
        val c = ch.code
        return c in 0x3041..0x3096 || c in 0x309D..0x309F ||
            c in 0x30A1..0x30FA || c == 0x30FC ||
            c in 0x31F0..0x31FF || c in 0xFF66..0xFF9D
    }

    private fun isHan(ch: Char): Boolean {
        val c = ch.code
        return c in 0x3400..0x9FFF || c in 0xF900..0xFAFF
    }

    private fun isHangul(ch: Char): Boolean {
        val c = ch.code
        return c in 0xAC00..0xD7A3 || c in 0x1100..0x11FF || c in 0x3130..0x318F
    }

    private fun isCjk(ch: Char): Boolean {
        val c = ch.code
        return c in 0x3040..0x30FF || c in 0x31F0..0x31FF || c in 0xFF66..0xFF9F ||
            c in 0x3400..0x9FFF || c in 0xF900..0xFAFF || c in 0xAC00..0xD7A3
    }

    /**
     * Cleans common OCR leftovers glued to an artist name:
     * "Yunomi (ゆのみ),明けない夜、醒.." -> "Yunomi (ゆのみ)",
     * "Aiobahn/nayuta (なゆた)0AM (F.." -> "Aiobahn/nayuta (なゆた)",
     * "小松未歩(こまつみほ)小松 未歩3r.." -> "小松未歩(こまつみほ)".
     */
    private fun tidyArtist(raw: String, title: String): String {
        var a = raw
        val t = normalize(title)
        if (a.endsWith("-?") && a.dropLast(2).count(::isHan) >= 2) a = a.dropLast(2).trim()
        // The long-vowel mark can represent a separator before a clipped Latin album.
        if ('ー' in a && a.endsWith('…')) {
            val suffix = a.substringAfterLast('ー').dropLast(1)
            if (suffix.length >= 2 && suffix.all { it in 'A'..'Z' || it in 'a'..'z' } &&
                t.startsWith(normalize(suffix))) a = a.substringBeforeLast('ー').trim()
        }
        // A comma followed by a repeat of the title prefix.
        val comma = a.indexOfFirst { it == ',' || it == '，' }
        if (comma > 0 && t.length >= 3) {
            val tail = normalize(a.substring(comma + 1))
            if (tail.isNotEmpty() && (tail.startsWith(t.take(3)) || t.startsWith(tail.take(3)))) {
                a = a.substring(0, comma).trim()
            }
        }
        // The whole title appears after a closing bracket or space inside the artist string.
        if (t.length >= 3) {
            val idx = a.indexOf(title, ignoreCase = true)
            if (idx > 0) {
                val before = a[idx - 1]
                if (before == ')' || before == '）' || before == '·' || before == '•' || before == ',' || before == '，') {
                    a = a.substring(0, idx).trimEnd(' ', '-', '–', '—', '·', '•', ':', '：', ',', '，')
                }
            }
        }
        // "Name(kana)Name..." — the name repeats after the bracket.
        val open = a.indexOfFirst { it == '(' || it == '（' }
        val close = a.indexOfFirst { it == ')' || it == '）' }
        if (open > 0 && close > open) {
            val head = normalize(a.substring(0, open))
            val tail = normalize(a.substring(close + 1))
            if (head.length >= 2 && tail.isNotEmpty() &&
                (tail.startsWith(head.take(minOf(head.length, 3))) ||
                    (t.length >= 2 && tail.startsWith(t.take(2))))
            ) {
                a = a.substring(0, close + 1).trim()
            }
        }
        return a.trimEnd('、', ',', '，', ' ')
    }

    /** Removes a trailing copy of the title from an artist line ("MY LITTLE LOVER Hello,Again"). */
    private fun stripTitleSuffix(artist: String, title: String): String? {
        val target = normalize(title)
        if (target.length < 2) return null
        var i = artist.length - 1
        var j = title.length - 1
        while (i >= 0 && j >= 0) {
            val ca = artist[i]
            val ct = title[j]
            if (ca.lowercaseChar() == ct.lowercaseChar()) {
                i--
                j--
            } else if (!ca.isLetterOrDigit()) {
                i--
            } else {
                return null
            }
        }
        if (j >= 0) return null
        // A very short title after a plain space ("Loco" in "Summer Go Loco") is part of the
        // artist name; only a separated repeat ("Troye Sivan-WILD") is a title suffix.
        if (target.length < 5 && i >= 0 && artist[i].isWhitespace()) return null
        val rest = artist.substring(0, i + 1).trimEnd(' ', '-', '–', '—', '·', '•', ':', '：', ',', '，')
        return rest.takeIf { it.isNotBlank() && normalize(it) != target }
    }

    private fun normalize(text: String): String = nonWord.replace(text.lowercase(), "")
}
