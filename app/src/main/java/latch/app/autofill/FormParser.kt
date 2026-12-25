package latch.app.autofill

import android.app.assist.AssistStructure
import android.app.assist.AssistStructure.ViewNode
import android.text.InputType
import android.view.View
import android.view.autofill.AutofillId

/** The parts of a screen element that matter for spotting login fields. */
data class Node(
    val id: AutofillId?, val hints: List<String> = emptyList(), val htmlTag: String? = null, val html: Map<String, String> = emptyMap(),
    val inputType: Int = 0, val name: String = "", val editable: Boolean = false, val focused: Boolean = false,
    val site: String? = null, val value: String? = null,
)

data class Form(val site: String?, val username: Node?, val password: Node?, val code: Node?) {
    val ids get() = listOfNotNull(username?.id, password?.id, code?.id).toTypedArray()
}

object FormParser {
    private val USER = Regex("user|e-?mail|login|phone|mobile|account|\\buid\\b|customer.?id", RegexOption.IGNORE_CASE)
    private val CODE = Regex("one-time-code|\\botp\\b|otpcode|2fa|totp|verification.?code|auth.?code", RegexOption.IGNORE_CASE)
    private val NOT_USER = Regex("search|captcha|coupon|promo|comment|message", RegexOption.IGNORE_CASE)

    fun parse(structure: AssistStructure) = find(buildList { for (i in 0 until structure.windowNodeCount) read(structure.getWindowNodeAt(i).rootViewNode, null) })

    /** Picks the login fields, all from the same website: a page can embed frames from others. */
    fun find(all: List<Node>): Form? {
        val fields = all.filter { it.id != null && it.editable }
        val site = (fields.find { it.focused } ?: fields.find(::isPassword) ?: fields.find(::isCode) ?: fields.firstOrNull())?.site
        val here = fields.filter { it.site == site }
        val password = here.filter(::isPassword).let { list -> list.find { it.focused } ?: list.firstOrNull() }
        val code = here.find { isCode(it) && it !== password }
        val named = here.filter { it !== password && it !== code && isUsername(it) }
        val before = if (password == null) emptyList() else here.take(here.indexOf(password)).filter { it !== code && !isPassword(it) && !NOT_USER.containsMatchIn(words(it)) }
        val username = named.find { it.focused } ?: named.lastOrNull { password == null || here.indexOf(it) < here.indexOf(password) } ?: before.lastOrNull()
        return if (username == null && password == null && code == null) null else Form(site, username, password, code)
    }

    private fun words(n: Node) = (n.hints + listOfNotNull(n.name, n.html["name"], n.html["id"], n.html["autocomplete"], n.html["placeholder"], n.html["label"])).joinToString(" ")

    private fun isPassword(n: Node): Boolean {
        if (n.hints.any { it.equals("password", true) || it.contains("current-password", true) || it.contains("new-password", true) || it.equals("newPassword", true) }) return true
        if (n.htmlTag != null) return n.html["type"].equals("password", true) && !isCode(n)
        val variation = n.inputType and InputType.TYPE_MASK_VARIATION
        return when (n.inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD && n.name.contains("pass", true)
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD && !isCode(n)
            else -> false
        }
    }

    private fun isCode(n: Node) = CODE.containsMatchIn(words(n))

    private fun isUsername(n: Node): Boolean {
        if (isPassword(n) || isCode(n) || NOT_USER.containsMatchIn(words(n))) return false
        if (n.htmlTag != null && n.html["type"]?.lowercase() !in setOf(null, "", "text", "email", "tel")) return false
        return USER.containsMatchIn(words(n))
    }

    private fun MutableList<Node>.read(v: ViewNode, parentSite: String?) {
        val site = v.webDomain?.let { (v.webScheme ?: "https") + "://" + it } ?: parentSite
        val html = v.htmlInfo
        val attributes = html?.attributes.orEmpty().associate { it.first.lowercase() to it.second.orEmpty() }
        if (v.visibility == View.VISIBLE) add(Node(
            v.autofillId, v.autofillHints.orEmpty().toList(), html?.tag?.lowercase(), attributes, v.inputType,
            listOfNotNull(v.idEntry, v.hint).joinToString(" "),
            v.autofillType == View.AUTOFILL_TYPE_TEXT && (html == null || html.tag.equals("input", true)), v.isFocused, site,
            v.autofillValue?.takeIf { it.isText }?.textValue?.toString(),
        ))
        for (i in 0 until v.childCount) read(v.getChildAt(i), site)
    }
}
