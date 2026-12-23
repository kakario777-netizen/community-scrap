package com.kakario.communityscrap.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.kakario.communityscrap.PageCheck
import com.kakario.communityscrap.Site
import org.json.JSONTokener

/**
 * 사이트 목록을 원래 화면 그대로 여는 창.
 * copy=false: 사람 확인 화면. 사용자가 직접 통과하면 저절로 닫히고 목록을 다시 불러온다.
 * copy=true : 페이지 구조 복사. 글을 눌러 들어가서도 복사할 수 있다.
 */
@Composable
fun SiteWebScreen(site: Site, startUrl: String, copy: Boolean, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var progress by remember { mutableIntStateOf(0) }
    var web by remember { mutableStateOf<WebView?>(null) }
    var closed by remember { mutableStateOf(false) }
    fun finish() {
        if (closed) return
        closed = true
        CookieManager.getInstance().flush()
        onDone()
    }
    BackHandler {
        val w = web
        if (w != null && w.canGoBack()) w.goBack() else finish()
    }
    Column(Modifier.fillMaxSize()) {
        Bar(if (copy) "${site.label} 구조 복사" else "${site.label} 확인", onBack = { finish() }) {
            if (copy) TextButton(onClick = {
                web?.evaluateJavascript(PageCheck.STRUCTURE_JS) { js ->
                    val s = runCatching { JSONTokener(js).nextValue() as? String }.getOrNull()
                    if (s.isNullOrBlank()) Toast.makeText(ctx, "복사하지 못했어요. 페이지가 다 열린 뒤 다시 눌러 주세요.", Toast.LENGTH_SHORT).show()
                    else {
                        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                            .setPrimaryClip(ClipData.newPlainText("페이지 구조", s))
                        Toast.makeText(ctx, "복사했어요. 채팅에 붙여넣어 주세요.", Toast.LENGTH_SHORT).show()
                    }
                }
            }) { Text("복사", fontWeight = FontWeight.Bold) }
            else TextButton(onClick = { finish() }) { Text("완료", fontWeight = FontWeight.Bold) }
        }
        if (progress in 1..99) {
            LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth().height(2.dp))
        }
        Text(
            if (copy) "페이지가 다 열리면 '복사'를 누르세요. 글 내용과 로그인 정보는 빠져요."
            else "아래에서 사람 확인을 해 주세요. 통과하면 저절로 돌아가요.",
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            fontSize = 12.sp, color = Sub,
        )
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { c ->
                WebView(c).apply {
                    setupCommon()
                    var failed = false
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView, newProgress: Int) { progress = newProgress }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) { failed = false }

                        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                            if (request.isForMainFrame) failed = true
                        }

                        override fun onPageFinished(view: WebView, url: String?) {
                            CookieManager.getInstance().flush()
                            if (copy || failed) return
                            // 확인 화면이 사라지고 진짜 페이지가 열렸으면 닫는다
                            view.postDelayed({
                                val t = view.title
                                if (!failed && view.progress == 100 && !t.isNullOrBlank() && !PageCheck.isCheckTitle(t)) finish()
                            }, 900)
                        }
                    }
                    loadUrl(startUrl)
                    web = this
                }
            },
            onRelease = { it.destroy() },
        )
    }
}
