package com.pamneuroncraft.jobapplicationtracker.domain.util

object EmailSearchQueryBuilder {

    private const val MAX_TRACKED_COMPANY_TERMS = 20
    private val LEGAL_SUFFIXES = Regex(
        "\\b(inc|llc|corp|corporation|ltd|limited|co|company|gmbh|plc)\\b\\.?",
        RegexOption.IGNORE_CASE
    )
    private val GENERIC_FIRST_WORDS = setOf(
        "the", "new", "one", "red", "blue", "first", "american", "national",
        "united", "global", "international", "general", "capital", "digital",
        "smart", "health", "tech", "data", "cloud", "media", "group", "open",
        "next", "best", "core", "pro", "all", "us", "usa"
    )

    fun buildGmailQuery(afterSeconds: Long, activeCompanyNames: List<String> = emptyList()): String {
        val companyTerms = extractCompanySearchTerms(activeCompanyNames)

        return buildString {
            append("after:")
            append(afterSeconds.coerceAtLeast(0L))
            append(" -in:sent -in:drafts -in:spam -in:trash (")
            append(
                "subject:(application OR interview OR offer OR rejected OR update OR interest " +
                    "OR assessment OR status OR candidacy OR position OR role OR recruitment " +
                    "OR career OR opportunity OR \"next steps\" OR \"next step\" OR \"thank you\" " +
                    "OR \"job inquiry\" OR \"phone screen\" OR \"technical screen\" " +
                    "OR \"intro call\" OR \"coding challenge\" OR \"take-home\" OR onsite " +
                    "OR \"employment agreement\" OR \"offer letter\" OR congratulations) "
            )
            append("OR \"thank you for applying\" ")
            append("OR \"thank you for your interest\" ")
            append("OR \"thank you for taking the time\" ")
            append("OR \"moving forward\" ")
            append("OR \"move forward\" ")
            append("OR \"careful consideration\" ")
            append("OR \"careful review\" ")
            append("OR \"other candidates\" ")
            append("OR \"pursue a candidate\" ")
            append("OR \"your application\" ")
            append("OR \"recruitment\" ")
            append("OR \"talent acquisition\" ")
            append("OR \"interview\" ")
            append("OR \"phone screen\" ")
            append("OR \"technical screen\" ")
            append("OR \"intro call\" ")
            append("OR \"job inquiry\" ")
            append("OR \"hiring manager\" ")
            append("OR \"coding challenge\" ")
            append("OR \"coding assessment\" ")
            append("OR \"take-home\" ")
            append("OR \"virtual onsite\" ")
            append("OR \"hackerrank\" ")
            append("OR \"codesignal\" ")
            append("OR \"codility\" ")
            append("OR \"karat\" ")
            append("OR \"calendly\" ")
            append("OR \"microsoft bookings\" ")
            append("OR \"goodtime\" ")
            append("OR \"pleased to offer\" ")
            append("OR \"thrilled to offer\" ")
            append("OR \"excited to offer\" ")
            append("OR \"delighted to offer\" ")
            append("OR \"happy to offer\" ")
            append("OR \"offer of employment\" ")
            append("OR \"job offer\" ")
            append("OR \"offer letter\" ")
            append("OR \"extend an offer\" ")
            append("OR \"extending an offer\" ")
            append("OR \"formal offer\" ")
            append("OR \"verbal offer\" ")
            append("OR \"contingent offer\" ")
            append("OR \"offer package\" ")
            append("OR \"compensation package\" ")
            append("OR \"employment agreement\"")

            if (companyTerms.isNotEmpty()) {
                val companyClause = companyTerms.joinToString(" OR ") { "\"$it\"" }
                append(" OR (($companyClause) ")
                append(
                    "(interview OR screen OR call OR chat OR meeting OR booking OR appointment " +
                        "OR inquiry OR teams OR zoom OR webex OR meet OR calendar OR invite " +
                        "OR confirmed OR job OR role OR position OR application OR candidate " +
                        "OR recruiting OR offer OR compensation OR agreement OR docusign OR assessment))"
                )
            }
            append(")")
        }
    }

    internal fun extractCompanySearchTerms(companyNames: List<String>): List<String> {
        val terms = linkedSetOf<String>()

        for (raw in companyNames) {
            val cleaned = raw
                .replace("®", "")
                .replace("™", "")
                .replace("©", "")
                .replace(LEGAL_SUFFIXES, "")
                .replace(Regex("[\"'():{}\\[\\]]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()

            if (cleaned.length < 2) continue
            terms.add(cleaned)

            // Also include a distinctive first word (e.g., "CVS" from "CVS Health")
            // because booking/invite emails often shorten the company name.
            val words = cleaned.split(" ").filter { it.isNotBlank() }
            if (words.size >= 2) {
                val first = words.first()
                if (first.length >= 3 && first.lowercase() !in GENERIC_FIRST_WORDS) {
                    terms.add(first)
                }
            }

            if (terms.size >= MAX_TRACKED_COMPANY_TERMS) break
        }

        return terms.take(MAX_TRACKED_COMPANY_TERMS)
    }
}
