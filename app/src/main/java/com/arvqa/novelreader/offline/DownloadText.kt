package com.arvqa.novelreader.offline

import java.util.Locale

/** What a feasibility check concluded, in a sentence. */
fun outcomeText(outcome: Outcome): String = when (outcome) {
    Outcome.Supported -> "This novel looks downloadable. Every chapter that was tried could be read."
    Outcome.Partial -> "Some of this novel may not download."
    Outcome.Unsupported -> "This novel can't be downloaded."
    Outcome.Inconclusive -> "The check couldn't finish. Try again later."
}

/** How the chapters a feasibility check tried went, a fact per line. */
fun reportLines(report: Report): List<String> = buildList {
    add("${report.samples.size} tested: ${report.passed} read, ${report.failed} failed. The others are checked as they download.")
    report.samples.filter { it.error != null }.forEach { add("${it.title.ifEmpty { it.url }}: ${errorText(it.error!!)}.") }
}

/** Why a chapter or page failed, as the end of a sentence. */
fun errorText(error: ChapterError): String = when (error) {
    ChapterError.Network -> "no connection, or the site didn't answer"
    ChapterError.Server -> "the site had an error"
    ChapterError.RateLimited -> "the site says it is getting too many requests"
    ChapterError.NotFound -> "the page doesn't exist"
    ChapterError.Forbidden -> "the site refused the page"
    ChapterError.SignIn -> "the site asks you to sign in"
    ChapterError.Captcha -> "the site asks to check that you are human"
    ChapterError.OffSite -> "the page led to another site"
    ChapterError.WrongChapter -> "the page showed a different chapter"
    ChapterError.NoText -> "no chapter text was found"
    ChapterError.Short -> "too little text for a chapter"
    ChapterError.MissingFile -> "the saved file is missing"
    ChapterError.Corrupted -> "the saved file is damaged"
}

internal fun megabytes(bytes: Long): String = String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))

/** What stopped a download, and what the reader can do about it. [reason] is a [PauseReason]'s name. */
fun pauseText(reason: String?): String = when (reason?.let { name -> PauseReason.entries.find { it.name == name } }) {
    PauseReason.SignIn -> "The site asks you to sign in. Open a chapter from the novel's page, sign in there, then resume."
    PauseReason.Captcha -> "The site asks to check that you are human. Open a chapter from the novel's page, pass the check, then resume."
    PauseReason.Forbidden -> "The site refused the page. Open a chapter from the novel's page to see why, then resume."
    PauseReason.RateLimited -> "The site says it is getting too many requests. Resume later."
    PauseReason.Network -> "No connection. Resume when you are back online."
    PauseReason.Storage -> "The phone is almost out of storage. Free some space, then resume."
    PauseReason.Failures -> "Several chapters in a row failed. Open a chapter from the novel's page to check the site, then resume."
    PauseReason.TimeLimit -> "Android stops background downloads after six hours a day. Open the app and resume."
    PauseReason.Wifi -> "The phone isn't on Wi-Fi. Connect to Wi-Fi, or turn off Wi-Fi only, then resume."
    null -> ""
}
