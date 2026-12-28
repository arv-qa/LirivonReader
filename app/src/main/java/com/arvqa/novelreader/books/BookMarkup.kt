package com.arvqa.novelreader.books

import java.io.ByteArrayInputStream
import org.jsoup.Jsoup
import org.jsoup.nodes.CDataNode
import org.jsoup.nodes.Comment
import org.jsoup.nodes.DataNode
import org.jsoup.nodes.Document
import org.jsoup.nodes.DocumentType
import org.jsoup.nodes.Element
import org.jsoup.nodes.Entities
import org.jsoup.nodes.ProcessingInstruction
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser

/**
 * A book's page, HTML or SVG, without anything that runs or that loads another page inside
 * it: scripts, event handlers, script links and frames. Books come from anywhere and
 * Readium leaves JavaScript on, for its own use. [xml] is false for the older HTML pages
 * that are not well-formed XML.
 */
internal fun withoutScripts(page: ByteArray, xml: Boolean): ByteArray {
    // Without a charset, jsoup takes it from the page itself and falls back to UTF-8.
    val document = Jsoup.parse(ByteArrayInputStream(page), null, "", if (xml) Parser.xmlParser() else Parser.htmlParser())
    // A doctype can add handlers to every tag, and XHTML shows the same without one.
    if (xml) document.childNodes().filterIsInstance<DocumentType>().forEach { it.remove() }
    // An XSLT style sheet can write scripts into the page.
    document.childNodes().filter { it is ProcessingInstruction && it.target() == "xml-stylesheet" && !it.data().contains("text/css") }
        .forEach { it.remove() }
    document.allElements.toList().forEach { element ->
        when (localName(element.tagName())) {
            "script", "iframe", "frame", "embed" -> element.remove()
            // Its content is what shows when the object can't, usually a picture.
            "object" -> element.unwrap()
            "meta" -> if (element.attr("http-equiv").trim().equals("refresh", ignoreCase = true)) element.remove()
            else -> Unit
        }
        dropScriptAttributes(element)
    }
    dropMarkupInText(document)
    refuseInlineScripts(document)
    document.outputSettings().prettyPrint(false).escapeMode(Entities.EscapeMode.xhtml)
    document.charset(Charsets.UTF_8)
    return document.outerHtml().toByteArray()
}

/** Leaves "<" only where a tag starts, so that a browser finds no tags here but those that were looked at. */
private fun dropMarkupInText(document: Document) {
    document.nodeStream().toList().forEach { node ->
        when (node) {
            is Comment -> node.remove()
            is CDataNode -> node.replaceWith(TextNode(node.wholeText))
            is DataNode -> node.setWholeData(TAG_START.replace(node.wholeData, ""))
            is DocumentType, is ProcessingInstruction -> if (node.outerHtml().trim().indexOf('<', 1) > 0) node.remove()
            else -> Unit
        }
    }
}

/** Tells the browser to run no script written in [document] itself. Those that Readium adds are files. */
private fun refuseInlineScripts(document: Document) {
    val html = document.firstElementChild()?.takeIf { localName(it.tagName()) == "html" } ?: return
    val head = html.children().find { localName(it.tagName()) == "head" } ?: html.prependElement("head")
    // Readium's address has a "_", which can't be in such a rule.
    head.prependElement("meta").attr("http-equiv", "Content-Security-Policy").attr("content", "script-src https:")
}

private fun dropScriptAttributes(element: Element) {
    val unsafe = element.attributes().asList().filter { attribute ->
        val name = localName(attribute.key)
        name.startsWith("on") || (name in ADDRESSES && SPACES.replace(attribute.value, "").contains("javascript:", ignoreCase = true))
    }
    unsafe.forEach { element.removeAttr(it.key) }
}

/** The name without its namespace prefix, as `svg:script` runs like `script`. */
private fun localName(name: String): String = name.substringAfterLast(':').lowercase()

/** Attributes that hold an address, and those that SVG animations use to change one. */
private val ADDRESSES = setOf("href", "src", "action", "formaction", "data", "to", "from", "by", "values")

/** A style sheet has "<" too, but not like this. */
private val TAG_START = Regex("<(?=[a-zA-Z/!?])")

/** Browsers skip these inside an address, so `java&#10;script:` is one too. */
private val SPACES = Regex("[\\s\\p{Cntrl}]+")
