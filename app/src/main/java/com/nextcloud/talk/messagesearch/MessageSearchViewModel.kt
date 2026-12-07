/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2022 Álvaro Brey <alvaro@alvarobrey.com>
 * SPDX-FileCopyrightText: 2022 Nextcloud GmbH
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.messagesearch

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.talk.api.NcApiCoroutines
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.logger.Logger
import com.nextcloud.talk.models.domain.SearchMessageEntry
import com.nextcloud.talk.models.json.participants.Participant
import com.nextcloud.talk.repositories.unifiedsearch.UnifiedSearchRepository
import com.nextcloud.talk.utils.ApiUtils
import com.nextcloud.talk.utils.database.user.CurrentUserProviderOld
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Install PlantUML plugin to render this state diagram
 * @startuml
 * hide empty description
 * [*] --> InitialState
 * InitialState --> LoadingState
 * LoadingState --> EmptyState
 * LoadingState --> LoadedState
 * LoadingState --> LoadingState
 * LoadedState --> LoadingState
 * EmptyState --> LoadingState
 * LoadingState --> ErrorState
 * ErrorState --> LoadingState
 * @enduml
 */
class MessageSearchViewModel @Inject constructor(
    private val unifiedSearchRepository: UnifiedSearchRepository,
    private val currentUserProvider: CurrentUserProviderOld,
    private val logger: Logger,
    private val ncApiCoroutines: NcApiCoroutines
) : ViewModel() {

    sealed class ViewState
    object InitialState : ViewState()
    object LoadingState : ViewState()
    object EmptyState : ViewState()
    object ErrorState : ViewState()
    class LoadedState(val results: List<SearchMessageEntry>, val hasMore: Boolean) : ViewState()
    class FinishedState(val selectedMessageId: String, val selectedThreadId: String?) : ViewState()

    private lateinit var messageSearchHelper: MessageSearchHelper

    private val _state: MutableLiveData<ViewState> = MutableLiveData(InitialState)
    val state: LiveData<ViewState>
        get() = _state

    private val _filter: MutableLiveData<MessageSearchFilter> = MutableLiveData(MessageSearchFilter())
    val filter: LiveData<MessageSearchFilter>
        get() = _filter

    private val _senders: MutableLiveData<List<Participant>?> = MutableLiveData(null)

    /** Users of the conversation that can be picked as sender filter; null until loaded. */
    val senders: LiveData<List<Participant>?>
        get() = _senders

    private var currentUser: User = currentUserProvider.currentUser.blockingGet()
    private var searchJob: Job? = null
    private lateinit var roomToken: String
    private var query: String = ""

    fun initialize(roomToken: String) {
        this.roomToken = roomToken
        messageSearchHelper = MessageSearchHelper(
            unifiedSearchRepository,
            currentUser,
            roomToken
        )
    }

    fun onQueryTextChange(newText: String) {
        query = newText
        search()
    }

    fun setSender(participant: Participant?) {
        _filter.value = filterValue().copy(personId = participant?.actorId, personName = participant?.displayName)
        search()
    }

    fun setDateRange(since: Long?, until: Long?) {
        _filter.value = filterValue().copy(since = since, until = until)
        search()
    }

    @Suppress("Detekt.TooGenericExceptionCaught")
    fun loadSenders() {
        if (_senders.value != null) {
            return
        }
        viewModelScope.launch {
            try {
                val apiVersion = ApiUtils.getConversationApiVersion(currentUser, intArrayOf(ApiUtils.API_V4, 1))
                val participants = ncApiCoroutines.getParticipants(
                    ApiUtils.getCredentials(currentUser.username, currentUser.token)!!,
                    ApiUtils.getUrlForParticipants(apiVersion, currentUser.baseUrl, roomToken)
                ).ocs?.data.orEmpty()
                _senders.value = participants
                    .filter { it.actorType == Participant.ActorType.USERS && !it.actorId.isNullOrEmpty() }
                    .sortedBy { it.displayName.orEmpty().lowercase() }
            } catch (e: Exception) {
                logger.e(TAG, "loadSenders:", e)
                _senders.value = emptyList()
            }
        }
    }

    private fun filterValue(): MessageSearchFilter = _filter.value ?: MessageSearchFilter()

    /**
     * Searches with the current query and filter. An empty query is allowed while a filter is set,
     * then every message matching the filter is listed.
     */
    @Suppress("Detekt.TooGenericExceptionCaught")
    private fun search() {
        val filter = filterValue()
        val canSearch = query.length >= MIN_CHARS_FOR_SEARCH || (query.isEmpty() && !filter.isEmpty)
        if (!canSearch) {
            if (query.isEmpty()) {
                searchJob?.cancel()
                _state.value = InitialState
            }
            return
        }
        _state.value = LoadingState
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            try {
                val results = messageSearchHelper.startMessageSearch(query, filter)
                onReceiveResults(results)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(e)
            }
        }
    }

    fun loadMore() {
        _state.value = LoadingState
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            try {
                val results = messageSearchHelper.loadMore()
                results?.let { onReceiveResults(it) }
            } catch (e: Exception) {
                onError(e)
            }
        }
    }

    private fun onReceiveResults(results: MessageSearchHelper.MessageSearchResults) {
        if (results.messages.isEmpty()) {
            _state.value = EmptyState
        } else {
            _state.value = LoadedState(results.messages, results.hasMore)
        }
    }

    private fun onError(throwable: Throwable) {
        logger.e(TAG, "onError:", throwable)
        _state.value = ErrorState
    }

    fun refresh(query: String?) {
        onQueryTextChange(query.orEmpty())
    }

    fun selectMessage(messageEntry: SearchMessageEntry) {
        _state.value = FinishedState(messageEntry.messageId!!, messageEntry.threadId)
    }

    companion object {
        private val TAG = MessageSearchViewModel::class.java.simpleName
        private const val MIN_CHARS_FOR_SEARCH = 2
    }
}
