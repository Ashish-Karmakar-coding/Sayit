package org.quicknotes.pocket

import android.content.Context
import android.content.Intent
import android.text.SpannableString
import android.text.style.URLSpan
import android.text.util.Linkify
import android.widget.Toast
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextDecoration
import androidx.core.net.toUri
import androidx.core.text.util.LinkifyCompat

internal data class WebLink(val start: Int, val end: Int, val url: String)

internal fun webLinks(text: String): List<WebLink> {
    if ('.' !in text && "://" !in text) return emptyList()
    val spans = SpannableString(text)
    LinkifyCompat.addLinks(spans,Linkify.WEB_URLS)
    return spans.getSpans(0,text.length,URLSpan::class.java).mapNotNull { span ->
        val start = spans.getSpanStart(span)
        if (start > 0 && text[start-1] in "@/") return@mapNotNull null
        var raw = text.substring(start,spans.getSpanEnd(span)).trimEnd('.',',','!','?',':',';','”','’')
        if (raw.endsWith(')') && raw.count { it == ')' } > raw.count { it == '(' }) raw = raw.dropLast(1)
        val uri = (if ("://" in raw) raw else "https://$raw").toUri().normalizeScheme()
        if (uri.scheme !in setOf("https","http") || uri.host.isNullOrBlank()) null
        else WebLink(start,start+raw.length,uri.toString())
    }
}

internal fun Context.openWebLink(link: WebLink) {
    val intent = Intent(Intent.ACTION_VIEW,link.url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
    try {
        startActivity(intent)
    } catch (_: android.content.ActivityNotFoundException) {
        Toast.makeText(this,"No browser available",Toast.LENGTH_SHORT).show()
    }
}

internal fun AnnotatedString.withWebLinks(links: List<WebLink>, open: ((WebLink) -> Unit)? = null): AnnotatedString {
    if (links.isEmpty()) return this
    return buildAnnotatedString {
        append(this@withWebLinks)
        for (link in links) {
            addStyle(SpanStyle(textDecoration=TextDecoration.Underline),link.start,link.end)
            if (open != null) addLink(LinkAnnotation.Url(link.url,linkInteractionListener = { open(link) }),link.start,link.end)
        }
    }
}

// Observe short taps without intercepting text selection, long presses or vertical scrolling.
internal fun Modifier.editableLinks(links: List<WebLink>, layout: () -> TextLayoutResult?, open: (WebLink) -> Unit): Modifier {
    if (links.isEmpty()) return this
    return pointerInput(links) {
        awaitEachGesture {
            val down = awaitFirstDown(false,PointerEventPass.Initial)
            val result = layout() ?: return@awaitEachGesture
            val index = result.getOffsetForPosition(down.position)
            val link = links.firstOrNull { candidate ->
                listOf(index,index-1).any { i ->
                    i in candidate.start until candidate.end && i < result.layoutInput.text.length &&
                        result.getBoundingBox(i).contains(down.position)
                }
            } ?: return@awaitEachGesture
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                if (change.id != down.id || change.uptimeMillis-down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis ||
                    (change.position-down.position).getDistance() > viewConfiguration.touchSlop) break
                if (!change.pressed) {
                    change.consume()
                    open(link)
                    break
                }
            }
        }
    }
}
