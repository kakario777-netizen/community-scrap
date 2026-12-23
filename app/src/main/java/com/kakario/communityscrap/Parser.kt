package com.kakario.communityscrap

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/**
 * 사이트 페이지 HTML에서 글 목록을 뽑아낸다.
 * 사이트 디자인이 조금 바뀌어도 버티도록, 글 주소 패턴에 맞는 링크를 모두 찾은 뒤
 * 그 링크가 속한 줄(행)에서 제목·썸네일·댓글 수를 고른다.
 */
object Parser {

    private val titleSelectors = mapOf(
        Site.ARCA to listOf(".title", ".vrow-top .title"),
        Site.RULIWEB to listOf(".subject_link", "a.deco", ".subject .text_over", ".title_wrapper"),
        Site.GOODGAG to listOf(".title", ".subject", ".tit", "h2", "h3", "strong"),
        Site.DCINSIDE to listOf(".gall_tit a:not(.reply_numbox)", ".subjectin", ".subject-add .subjectin", ".detail-txt"),
        Site.FMKOREA to listOf("h3.title", ".title a", ".title", ".hotdeal_var8"),
        Site.BOBAEDREAM to listOf("a.bsubject", ".bsubject", ".txt", ".title"),
    )

    private val commentSelectors = listOf(
        ".comment-count", ".num_reply", ".reply_num", ".num_comment", ".comment_count", ".totreply", ".ct",
        ".cmt", ".comment", ".reply", ".cnt_cmt",
    )

    private val infoSelectors = mapOf(
        Site.ARCA to listOf(".vcol.col-author", ".user-info"),
        Site.RULIWEB to listOf(".writer", ".nick"),
        Site.GOODGAG to listOf(".nick", ".writer", ".name"),
        Site.DCINSIDE to listOf(".gall_writer .nickname", ".gall_writer", ".ginfo li:first-child"),
        Site.FMKOREA to listOf(".author", ".member"),
        Site.BOBAEDREAM to listOf(".author02", ".author"),
    )

    private val categorySelectors = mapOf(
        Site.ARCA to listOf(".badge", ".vrow-top .badge"),
        Site.RULIWEB to listOf(".divsn", ".category", ".cate"),
        Site.GOODGAG to listOf(".category", ".cate", ".tag", "[class*=category]", "[class*=cate]"),
        Site.DCINSIDE to listOf(".gall_subject", ".subject-add .sp-lst-txt"),
        Site.FMKOREA to listOf(".category a", ".category"),
        Site.BOBAEDREAM to listOf(".category", ".cate"),
    )
    private val timeSelectors = listOf("time", ".col-time", ".gall_date", ".time", ".date", ".regdate", ".datetime", "[class*=date]")
    private val viewSelectors = listOf(".col-view", ".gall_count", ".hit", ".view_count", ".views", ".count_view", ".read", ".count", "[class*=hit]", "[class*=view_cnt]")
    private val likeSelectors = listOf(".col-rate", ".gall_recommend", ".recomd", ".recomm", ".recommend", ".pc_voted_count", ".voted_count", ".like", ".likes", ".vote", ".up", "[class*=recom]", "[class*=like]")

    private fun textOf(row: Element, sels: List<String>, maxLen: Int): String? {
        for (sel in sels) {
            val el = row.selectFirst(sel) ?: continue
            val t = el.text().trim().replace(Regex("\\s+"), " ")
            if (t.isNotEmpty() && t.length <= maxLen) return t
        }
        return null
    }

    private fun numberOf(row: Element, sels: List<String>): Int? {
        for (sel in sels) {
            val t = row.selectFirst(sel)?.text()?.trim() ?: continue
            if (t.length > 14) continue
            val clean = t.replace(",", "")
            Regex("""(\d+(?:\.\d+)?)\s*만""").find(clean)?.let { return (it.groupValues[1].toDouble() * 10000).toInt() }
            Regex("""\d{1,9}""").find(clean)?.value?.toIntOrNull()?.let { return it }
        }
        return null
    }

    private fun pickTime(row: Element): String? {
        val t = row.selectFirst("time")
        if (t != null) {
            val txt = t.text().trim()
            if (txt.isNotEmpty() && txt.length <= 20) return txt
            val dt = t.attr("datetime")
            if (dt.length >= 16) return dt.substring(5, 16).replace('T', ' ').replace('-', '.')
        }
        return textOf(row, timeSelectors.drop(1), 20)
    }

    private fun pickCategory(site: Site, a: Element, row: Element): String? {
        for (sel in categorySelectors[site].orEmpty()) {
            val el = a.selectFirst(sel) ?: row.selectFirst(sel) ?: continue
            val t = el.text().trim().trim('[', ']', '(', ')').trim()
            if (t.isNotEmpty() && t.length <= 12 && !t.all { it.isDigit() }) return t
        }
        return null
    }

    private val boardIds = listOf("id", "code", "mid")
    private fun param(q: String?, k: String): String? =
        q?.split('&')?.firstOrNull { it.substringBefore('=').equals(k, true) }?.substringAfter('=', "")

    /** 게시판 페이지 안의 소분류 링크(같은 게시판 주소 + 분류 파라미터) */
    fun categories(site: Site, html: String, baseUrl: String): List<Category> {
        val base = runCatching { java.net.URI(baseUrl) }.getOrNull() ?: return emptyList()
        val basePath = (base.path ?: "").trimEnd('/')
        val keys = setOf("category", "cate", "ctg", "sca", "bo_cat", "cat", "division", "tag", "mode", "search_head", "exception_mode", "s_cate")
        val doc = Jsoup.parse(html, baseUrl)
        val out = LinkedHashMap<String, Category>()
        for (a in doc.select("a[href]")) {
            val href = a.absUrl("href").substringBefore('#')
            if (href.isEmpty() || site.postPattern.containsMatchIn(href)) continue
            val u = runCatching { java.net.URI(href) }.getOrNull() ?: continue
            if (u.host != base.host) continue
            val path = (u.path ?: "").trimEnd('/')
            if (!(path == basePath || path == "$basePath/list")) continue
            val query = u.rawQuery ?: continue
            // 같은 주소라도 게시판 번호(id·code·mid)가 다르면 다른 게시판
            if (boardIds.any { k -> param(base.rawQuery, k) != null && param(base.rawQuery, k) != param(query, k) }) continue
            val hit = query.split('&').any { kv ->
                val k = kv.substringBefore('=').lowercase()
                k in keys && kv.substringAfter('=', "").isNotEmpty()
            }
            if (!hit) continue
            val name = a.text().trim().replace(Regex("\\s+"), " ")
            if (name.isEmpty() || name.length > 15 || name.all { it.isDigit() }) continue
            if (name !in out) out[name] = Category(name, href)
        }
        return out.values.toList()
    }

    /** 목록 옆 칸·광고·쇼핑 묶음 안의 링크는 게시판 글이 아니다 */
    private val sideWords = Regex("""(^|[\s_-])(aside|sidebar|ad|ads|banner|shopping|shop|live-?shop|sponsor|promotion|footer)([\s_-]|$)""", RegexOption.IGNORE_CASE)

    private fun inSideArea(a: Element): Boolean {
        var n: Element? = a
        var d = 0
        while (n != null && d < 10) {
            if (n.tagName() == "aside" || n.tagName() == "footer") return true
            if (sideWords.containsMatchIn(n.className() + " " + n.id())) return true
            n = n.parent(); d++
        }
        return false
    }

    /** 제목이 날짜·시간·숫자뿐이면 글이 아니다 */
    private val notTitle = Regex("""^[\d\s.:/\-()년월일시분초전]+$""")

    /**
     * 사이트별 목록 규칙 (2026-12 실제 모바일 페이지로 확인한 구조).
     * 앱은 휴대폰 브라우저로 접속해서 루리웹·디시·보배는 모바일 사이트(m.~) 목록을 받는다.
     */
    private class RowSpec(
        val rows: String, val link: String, val title: String, val titleStrip: String = "",
        val category: String? = null, val comments: String? = null, val info: String? = null,
        val time: String? = null, val views: String? = null, val likes: String? = null,
        /** 전체 제목이 따로 들어 있는 곳 (있으면 우선) */
        val fullTitle: String? = null,
    )

    private val specs = mapOf(
        Site.ARCA to listOf(
            // 베스트 라이브: div.vrow.hybrid 안에 제목·아랫줄(작성자·시간)·썸네일이 각각 따로 링크
            RowSpec(
                rows = "div.vrow.hybrid:not(.notice)", link = "a.hybrid-title[href]", title = "a.hybrid-title",
                titleStrip = ".info, .media-icon", category = ".badges .badge", comments = ".comment-count",
                info = ".col-author", time = ".col-time time", views = ".vrow-bottom .col-view", likes = ".vrow-bottom .col-rate",
            ),
            // 일반 채널: 줄 전체가 하나의 링크 a.vrow (공지·광고 .notice 제외)
            RowSpec(
                rows = "a.vrow.column:not(.notice)", link = "a.vrow[href]", title = ".col-title .title",
                titleStrip = ".info, .media-icon", category = ".badges .badge", comments = ".comment-count",
                info = ".col-author", time = ".col-time time", views = ".vrow-bottom .col-view", likes = ".vrow-bottom .col-rate",
            ),
        ),
        // 고급유머: ul.photo > li (공지 li.notice 제외)
        Site.GOODGAG to listOf(RowSpec(
            rows = "ul.photo > li:not(.notice)", link = "p.subject a[href]", title = ".title",
            comments = ".reply", info = ".writer", time = ".date",
        )),
        // 루리웹 모바일: 본 목록 표만 (위·아래 인기글 위젯, 핫딜 줄 tr.other 제외)
        Site.RULIWEB to listOf(
            RowSpec(
                rows = "table.board_list_table tr.table_body:not(.other):not(.notice)", link = "a.subject_link[href*=/read/]",
                title = "a.subject_link[href*=/read/]", titleStrip = ".replycount, .num_reply, i",
                category = ".divsn", comments = ".replycount .num, .num_reply", info = ".writer",
                time = ".time", views = ".hit", likes = ".recomd",
            ),
        ),
        // 디시 모바일: ul.gall-detail-lst (공지 목록 #notice_list 제외), 제목 앞 [말머리]는 <b>
        Site.DCINSIDE to listOf(RowSpec(
            rows = "ul.gall-detail-lst > li", link = "a.lt[href]", title = ".subjectin", titleStrip = "b",
            // 일반 갤러리는 ginfo 첫 칸이 말머리(예: 일반), 실베는 제목 앞 <b>[갤]</b>. 시간은 닉네임 바로 다음 칸
            category = ".subjectin > b, .ginfo > li:first-child:not(.list-nick)", comments = ".ct", info = ".list-nick",
            time = ".ginfo > li.list-nick + li", likes = ".up-add span",
        )),
        // 에펨 모바일(m.fmkorea.com, 폰에서 복사한 구조로 확인): 핫딜 끼움 줄·공지·광고 제외.
        // 화면 제목은 스크립트가 '...'로 줄이므로 전체 제목이 든 a.read_more를 먼저 쓴다
        Site.FMKOREA to listOf(RowSpec(
            rows = "div.fm_best_widget > ul > li.li:not(.li_best2_hotdeal1)", link = "h3.title a[href]",
            title = "h3.title a", titleStrip = ".comment_count", fullTitle = "a.read_more",
            category = ".category", comments = ".comment_count", info = ".author", time = ".regdate", likes = ".voted_count",
        )),
        // 보배드림 모바일: ul.rank > li, 아래 줄 span.block = 말머리·작성자·시간·조회·추천
        Site.BOBAEDREAM to listOf(RowSpec(
            rows = "ul.rank > li", link = ".info > a[href]", title = ".txt .cont",
            category = ".txt2 .block:nth-of-type(1)", comments = ".txt5 .num",
            info = ".txt2 .block:nth-of-type(2)", time = ".txt2 .block:nth-of-type(3)",
        )),
    )

    private fun num(t: String?): Int? {
        val clean = t?.replace(",", "")?.trim() ?: return null
        Regex("""(\d+(?:\.\d+)?)\s*만""").find(clean)?.let { return (it.groupValues[1].toDouble() * 10000).toInt() }
        return Regex("""\d{1,9}""").find(clean)?.value?.toIntOrNull()
    }

    /** 줄 안에서 '조회 123' / '추천 45' 같은 글자를 찾는다 */
    private fun labeled(row: Element, label: String): Int? =
        row.getElementsContainingOwnText(label).firstNotNullOfOrNull { e ->
            Regex(label + """\s*([\d,.]+만?)""").find(e.text())?.groupValues?.get(1)?.let(::num)
        }

    private fun parseBySpec(site: Site, doc: org.jsoup.nodes.Document): List<Post> {
        for (spec in specs[site].orEmpty()) {
            val out = LinkedHashMap<String, Post>()
            for (row in doc.select(spec.rows)) {
                val a = row.selectFirst(spec.link) ?: continue
                val href = a.absUrl("href").substringBefore('#')
                val id = site.postPattern.find(href)?.groupValues?.last() ?: continue
                val tEl = spec.fullTitle?.let { row.selectFirst(it) }?.takeIf { it.text().isNotBlank() } ?: row.selectFirst(spec.title) ?: a
                val title = tEl.clone().apply { if (spec.titleStrip.isNotEmpty()) select(spec.titleStrip).remove() }
                    .text().replace(Regex("\\s+"), " ").trim()
                if (title.length < 2) continue
                fun txt(sel: String?) = sel?.let { row.selectFirst(it)?.text()?.trim(' ', '/')?.takeIf { t -> t.isNotEmpty() && t.length < 30 } }
                val cat = txt(spec.category)?.trim('[', ']', ' ')?.takeIf { it.length <= 12 }
                if (id !in out) out[id] = Post(
                    site, id, title, href,
                    thumb = pickThumb(row),
                    comments = num(txt(spec.comments)),
                    info = txt(spec.info),
                    category = cat,
                    time = txt(spec.time),
                    views = num(txt(spec.views)) ?: labeled(row, "조회"),
                    likes = num(txt(spec.likes)) ?: labeled(row, "추천"),
                )
            }
            if (out.isNotEmpty()) return out.values.toList()
        }
        return emptyList()
    }

    fun parse(site: Site, html: String, baseUrl: String): List<Post> {
        val bySpec = runCatching { parseBySpec(site, Jsoup.parse(html, baseUrl)) }.getOrDefault(emptyList())
        if (bySpec.isNotEmpty()) return bySpec
        val strict = parse(site, html, baseUrl, strict = true)
        return strict.ifEmpty { parse(site, html, baseUrl, strict = false) }
    }

    private fun parse(site: Site, html: String, baseUrl: String, strict: Boolean): List<Post> {
        val doc = Jsoup.parse(html, baseUrl)
        val found = LinkedHashMap<String, Post>()
        // 아카라이브: 채널 게시판이면 그 채널 글만 (다른 채널 홍보·쇼핑 글 제외)
        val arcaChannel = if (site == Site.ARCA) Regex("""arca\.live/b/([\w-]+)""").find(baseUrl)?.groupValues?.get(1) else null

        for (a in doc.select("a[href]")) {
            val href = a.absUrl("href")
            if (href.isEmpty()) continue
            val m = site.postPattern.find(href) ?: continue
            val id = m.groupValues.last()
            if (strict && arcaChannel != null && arcaChannel != "live" &&
                Regex("""arca\.live/b/([\w-]+)/""").find(href)?.groupValues?.get(1) != arcaChannel
            ) continue
            if (strict && inSideArea(a)) continue
            val row = rowOf(a, site)
            if (isNotice(a) || isNotice(row)) continue

            val rawTitle = pickTitle(site, a, row)
            var (title, cnt) = splitCount(rawTitle)
            val comments = cnt ?: pickComments(row)
            val thumb = pickThumb(row) ?: pickThumb(a)
            val info = infoSelectors[site]?.firstNotNullOfOrNull { sel ->
                row.selectFirst(sel)?.text()?.trim()?.takeIf { it.isNotEmpty() && it.length < 30 }
            }
            title = title.trim()
            val category = pickCategory(site, a, row)
            if (category != null && title.startsWith(category)) title = title.removePrefix(category).trim()
            val time = pickTime(row)
            val views = numberOf(row, viewSelectors)
            val likes = numberOf(row, likeSelectors)

            val prev = found[id]
            if (prev == null) {
                found[id] = Post(site, id, title, cleanUrl(href), thumb, comments, info, category, time, views, likes)
            } else {
                // 같은 글을 가리키는 링크가 여러 개(썸네일 링크, 제목 링크)면 합친다
                found[id] = prev.copy(
                    title = if (title.length > prev.title.length) title else prev.title,
                    thumb = prev.thumb ?: thumb,
                    comments = prev.comments ?: comments,
                    info = prev.info ?: info,
                    category = prev.category ?: category,
                    time = prev.time ?: time,
                    views = prev.views ?: views,
                    likes = prev.likes ?: likes,
                )
            }
        }
        return found.values.filter { it.title.length >= 2 && !notTitle.matches(it.title) }
    }

    private fun cleanUrl(href: String): String = href.substringBefore('#')

    /** 링크가 속한 한 줄. 줄 안에 다른 글 링크가 여럿 있으면 너무 넓게 잡은 것이므로 링크 자체를 쓴다. */
    private fun rowOf(a: Element, site: Site): Element {
        if (a.hasClass("vrow")) return a
        var cur: Element? = a.parent()
        var depth = 0
        while (cur != null && depth < 6) {
            val tag = cur.tagName()
            if (tag == "tr" || tag == "li" || tag == "article" || cur.hasClass("vrow") ||
                cur.className().contains("item") || cur.className().contains("row")
            ) {
                val ids = cur.select("a[href]").mapNotNull { site.postPattern.find(it.absUrl("href"))?.groupValues?.last() }.toSet()
                return if (ids.size <= 1) cur else a
            }
            if (tag == "body" || tag == "ul" || tag == "tbody" || tag == "table") break
            cur = cur.parent()
            depth++
        }
        return a
    }

    private fun isNotice(e: Element): Boolean {
        val c = e.className().lowercase()
        return c.contains("notice") || c.contains("ad_") || c.contains("-ad")
    }

    private fun pickTitle(site: Site, a: Element, row: Element): String {
        for (sel in titleSelectors[site].orEmpty()) {
            val t = (a.selectFirst(sel) ?: row.selectFirst(sel))?.let { el ->
                // 제목 안에 붙은 댓글수·말머리 아이콘 등을 빼고 본문 텍스트만
                el.clone().apply { select(".comment-count,.num_reply,.badge,.category,.vrow-preview,img").remove() }.text()
            }?.trim()
            if (!t.isNullOrEmpty() && t.length >= 2) return t
        }
        val own = a.text().trim()
        if (own.length >= 2) return own
        return a.attr("title").trim().ifEmpty { a.selectFirst("img[alt]")?.attr("alt")?.trim().orEmpty() }
    }

    private val countTail = Regex("""\s*[\[(]\s*(\d{1,5})\s*[\])]\s*$""")

    private fun splitCount(t: String): Pair<String, Int?> {
        val m = countTail.find(t) ?: return t to null
        return t.removeRange(m.range) to m.groupValues[1].toIntOrNull()
    }

    private fun pickComments(row: Element): Int? {
        for (sel in commentSelectors) {
            val txt = row.selectFirst(sel)?.text() ?: continue
            val n = Regex("""\d{1,5}""").find(txt)?.value?.toIntOrNull()
            if (n != null) return n
        }
        return null
    }

    private fun pickThumb(e: Element): String? {
        for (img in e.select("img")) {
            val src = listOf("data-src", "data-original", "data-lazy-src", "src")
                .map { img.absUrl(it).ifEmpty { img.attr(it) } }
                .firstOrNull { it.isNotBlank() && !it.startsWith("data:") }
            if (src == null) continue
            val full = if (src.startsWith("//")) "https:$src" else src
            val low = full.lowercase()
            if (low.contains("icon") || low.contains("emoticon") || low.contains("/level") ||
                low.contains("blank") || low.contains("noimg") || low.endsWith(".svg")
            ) continue
            val w = img.attr("width").toIntOrNull()
            if (w != null && w < 30) continue
            return full
        }
        // 배경 이미지로 썸네일을 넣는 경우
        e.select("[style*=background]").forEach { el ->
            Regex("""url\(['"]?([^'")]+)""").find(el.attr("style"))?.groupValues?.get(1)?.let { u ->
                return if (u.startsWith("//")) "https:$u" else org.jsoup.internal.StringUtil.resolve(el.baseUri(), u)
            }
        }
        return null
    }
}
