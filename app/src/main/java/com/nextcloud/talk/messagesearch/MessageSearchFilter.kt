/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.messagesearch

/**
 * Unified search filters of the Talk message providers.
 * [since] and [until] are Unix timestamps in seconds.
 */
data class MessageSearchFilter(
    val personId: String? = null,
    val personName: String? = null,
    val since: Long? = null,
    val until: Long? = null
) {
    val isEmpty: Boolean
        get() = personId == null && since == null && until == null
}
