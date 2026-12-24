package com.nchat.app.core.util

import com.nchat.app.data.model.CallRecord

/**
 * What the call list should show after a refresh.
 *
 * `refresh()` used to assign whatever came back, with a failure collapsed to an empty list — so
 * a call made in a tunnel, or a refresh from a screen reopened offline, emptied the history even
 * though every record was still on the phone. A failed fetch is not news: keep what is there and
 * try again later. A successful fetch is the truth, including when it is genuinely empty.
 */
fun historyAfterRefresh(previous: List<CallRecord>, fetched: List<CallRecord>?): List<CallRecord> =
    fetched ?: previous
