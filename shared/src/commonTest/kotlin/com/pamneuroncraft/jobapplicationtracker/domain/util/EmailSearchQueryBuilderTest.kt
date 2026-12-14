package com.pamneuroncraft.jobapplicationtracker.domain.util

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EmailSearchQueryBuilderTest {

    @Test
    fun buildGmailQuery_includesInterviewBookingAndTrackedCompanySignals() {
        val query = EmailSearchQueryBuilder.buildGmailQuery(
            afterSeconds = 1_700_000_000L,
            activeCompanyNames = listOf("CVS Health®", "DraftKings Inc.", "The New York Times")
        )

        assertTrue(query.startsWith("after:1700000000 -in:sent -in:drafts -in:spam -in:trash ("))
        assertTrue(query.contains("\"job inquiry\""))
        assertTrue(query.contains("\"microsoft bookings\""))
        assertTrue(query.contains("\"phone screen\""))
        assertTrue(query.contains("\"interview\""))
        assertTrue(query.contains("\"CVS Health\""))
        assertTrue(query.contains("\"CVS\""))
        assertTrue(query.contains("\"DraftKings\""))
        assertTrue(query.contains("\"The New York Times\""))
        // Generic first word "The" should not be added standalone
        assertFalse(query.contains("\"The\""))
        // Should include meeting/calendar qualifiers on the tracked company clause
        assertTrue(query.contains("booking OR appointment OR inquiry OR teams OR zoom"))
        assertTrue(query.contains("\"offer letter\""))
        assertTrue(query.contains("\"employment agreement\""))
        assertTrue(query.contains("\"compensation package\""))
        assertTrue(query.contains("\"extend an offer\""))
        assertTrue(query.contains("OR docusign OR"))
    }

    @Test
    fun extractCompanySearchTerms_sanitizesOperatorsAndCapsCount() {
        val companies = (1..30).map { "Company$it \"Corp\" (Inc)" }
        val terms = EmailSearchQueryBuilder.extractCompanySearchTerms(companies)

        assertTrue(terms.size <= 20)
        assertTrue(terms.all { !it.contains("\"") && !it.contains("(") && !it.contains(")") })
    }
}
