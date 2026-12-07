/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2023 Ezhil Shanmugham <ezhil56x.contact@gmail.com>
 * SPDX-FileCopyrightText: 2022 Álvaro Brey <alvaro@alvarobrey.com>
 * SPDX-FileCopyrightText: 2022 Nextcloud GmbH
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.messagesearch

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.TextUtils
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.widget.SearchView
import androidx.core.util.Pair
import androidx.lifecycle.Observer
import androidx.lifecycle.ViewModelProvider
import autodagger.AutoInjector
import com.google.android.material.chip.Chip
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.nextcloud.talk.R
import com.nextcloud.talk.activities.BaseActivity
import com.nextcloud.talk.adapters.items.LoadMoreResultsItem
import com.nextcloud.talk.adapters.items.MessageResultItem
import com.nextcloud.talk.application.NextcloudTalkApplication
import com.nextcloud.talk.conversationlist.ConversationsListActivity
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.databinding.ActivityMessageSearchBinding
import com.nextcloud.talk.models.json.participants.Participant
import com.nextcloud.talk.utils.bundle.BundleKeys
import com.nextcloud.talk.utils.rx.SearchViewObservable.Companion.observeSearchView
import eu.davidea.flexibleadapter.FlexibleAdapter
import eu.davidea.flexibleadapter.items.AbstractFlexibleItem
import eu.davidea.viewholders.FlexibleViewHolder
import io.reactivex.Observable
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.disposables.Disposable
import io.reactivex.schedulers.Schedulers
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@AutoInjector(NextcloudTalkApplication::class)
class MessageSearchActivity : BaseActivity() {

    @Inject
    lateinit var viewModelFactory: ViewModelProvider.Factory

    private lateinit var binding: ActivityMessageSearchBinding
    private lateinit var searchView: SearchView

    private lateinit var user: User

    private lateinit var viewModel: MessageSearchViewModel

    private var searchViewDisposable: Disposable? = null
    private var adapter: FlexibleAdapter<AbstractFlexibleItem<*>>? = null

    private val onBackPressedCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            setResult(Activity.RESULT_CANCELED)
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NextcloudTalkApplication.sharedApplication!!.componentApplication.inject(this)

        binding = ActivityMessageSearchBinding.inflate(layoutInflater)
        setupActionBar()
        setContentView(binding.root)
        initSystemBars()

        viewModel = ViewModelProvider(this, viewModelFactory)[MessageSearchViewModel::class.java]
        user = currentUserProviderOld.currentUser.blockingGet()
        val roomToken = intent.getStringExtra(BundleKeys.KEY_ROOM_TOKEN)!!
        viewModel.initialize(roomToken)
        setupStateObserver()
        setupFilters()

        binding.swipeRefreshLayout.setOnRefreshListener {
            viewModel.refresh(searchView.query?.toString())
        }

        onBackPressedDispatcher.addCallback(this, onBackPressedCallback)
    }

    private fun setupActionBar() {
        setSupportActionBar(binding.messageSearchToolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        val conversationName = intent.getStringExtra(BundleKeys.KEY_CONVERSATION_NAME)
        supportActionBar?.title = conversationName
        viewThemeUtils.material.themeToolbar(binding.messageSearchToolbar)
    }

    private fun setupStateObserver() {
        viewModel.state.observe(this) { state ->
            when (state) {
                MessageSearchViewModel.InitialState -> showInitial()
                MessageSearchViewModel.EmptyState -> showEmpty()
                is MessageSearchViewModel.LoadedState -> showLoaded(state)
                MessageSearchViewModel.LoadingState -> showLoading()
                MessageSearchViewModel.ErrorState -> showError()
                is MessageSearchViewModel.FinishedState -> onFinish()
            }
        }
    }

    private fun setupFilters() {
        val senderChip = binding.messageSearchFilterSender
        val dateChip = binding.messageSearchFilterDate
        listOf(senderChip, dateChip).forEach(viewThemeUtils.talk::themeChipFilter)

        senderChip.setOnClickListener {
            viewModel.loadSenders()
            showSenderDialogWhenLoaded()
        }
        senderChip.setOnCloseIconClickListener { viewModel.setSender(null) }
        dateChip.setOnClickListener { showDateRangePicker() }
        dateChip.setOnCloseIconClickListener { viewModel.setDateRange(null, null) }

        viewModel.filter.observe(this) { filter ->
            showChipValue(senderChip, filter.personName, R.string.tgm_search_filter_sender)
            showChipValue(dateChip, formatDateRange(filter), R.string.tgm_search_filter_date)
        }
    }

    private fun showChipValue(chip: Chip, value: String?, emptyText: Int) {
        chip.text = value ?: getString(emptyText)
        chip.isCheckable = true
        chip.isChecked = value != null
        chip.isCheckable = false
        chip.isCloseIconVisible = value != null
    }

    private fun showSenderDialogWhenLoaded() {
        viewModel.senders.observe(this, object : Observer<List<Participant>?> {
            override fun onChanged(value: List<Participant>?) {
                if (value == null) {
                    return
                }
                viewModel.senders.removeObserver(this)
                showSenderDialog(value)
            }
        })
    }

    private fun showSenderDialog(senders: List<Participant>) {
        if (senders.isEmpty()) {
            Snackbar.make(binding.root, R.string.tgm_search_filter_no_senders, Snackbar.LENGTH_SHORT).show()
            return
        }
        val names = listOf(getString(R.string.tgm_search_filter_any_sender)) + senders.map { it.displayName.orEmpty() }
        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.tgm_search_filter_sender)
            .setItems(names.toTypedArray()) { _, which ->
                viewModel.setSender(if (which == 0) null else senders[which - 1])
            }
        viewThemeUtils.dialog.colorMaterialAlertDialogBackground(this, builder)
        builder.show()
    }

    private fun showDateRangePicker() {
        val filter = viewModel.filter.value
        val builder = MaterialDatePicker.Builder.dateRangePicker()
            .setTitleText(R.string.tgm_search_filter_date)
        if (filter?.since != null && filter.until != null) {
            builder.setSelection(
                Pair(toPickerMillis(filter.since), toPickerMillis(filter.until - 1))
            )
        }
        val picker = builder.build()
        picker.addOnPositiveButtonClickListener { selection ->
            val first = selection.first ?: return@addOnPositiveButtonClickListener
            val last = selection.second ?: first
            viewModel.setDateRange(
                startOfDaySeconds(pickerDate(first)),
                startOfDaySeconds(pickerDate(last).plusDays(1))
            )
        }
        picker.show(supportFragmentManager, DATE_PICKER_TAG)
    }

    private fun formatDateRange(filter: MessageSearchFilter): String? {
        val since = filter.since ?: return null
        val until = filter.until ?: return null
        val formatter = DateTimeFormatter.ofPattern(DATE_PATTERN)
        val first = localDate(since)
        val last = localDate(until - 1)
        return if (first == last) {
            first.format(formatter)
        } else {
            "${first.format(formatter)} - ${last.format(formatter)}"
        }
    }

    private fun showError() {
        displayLoading(false)
        Snackbar.make(binding.root, "Error while searching", Snackbar.LENGTH_SHORT).show()
    }

    private fun showLoading() {
        displayLoading(true)
    }

    private fun displayLoading(loading: Boolean) {
        binding.swipeRefreshLayout.isRefreshing = loading
    }

    private fun showLoaded(state: MessageSearchViewModel.LoadedState) {
        displayLoading(false)
        binding.emptyContainer.emptyListView.visibility = View.GONE
        binding.messageSearchRecycler.visibility = View.VISIBLE
        setAdapterItems(state)
    }

    private fun setAdapterItems(state: MessageSearchViewModel.LoadedState) {
        val loadMoreItems = if (state.hasMore) {
            listOf(LoadMoreResultsItem)
        } else {
            emptyList()
        }
        val newItems =
            state.results.map { MessageResultItem(this, user, it, false, viewThemeUtils) } + loadMoreItems

        if (adapter != null) {
            adapter!!.updateDataSet(newItems)
        } else {
            createAdapter(newItems)
        }
    }

    private fun createAdapter(items: List<AbstractFlexibleItem<out FlexibleViewHolder>>) {
        adapter = FlexibleAdapter(items)
        binding.messageSearchRecycler.adapter = adapter
        adapter!!.addListener(object : FlexibleAdapter.OnItemClickListener {
            override fun onItemClick(view: View?, position: Int): Boolean {
                val item = adapter!!.getItem(position)
                when (item) {
                    is LoadMoreResultsItem -> {
                        viewModel.loadMore()
                    }
                    is MessageResultItem -> {
                        viewModel.selectMessage(item.messageEntry)
                    }
                }
                return false
            }
        })
    }

    private fun onFinish() {
        val state = viewModel.state.value
        if (state is MessageSearchViewModel.FinishedState) {
            val resultIntent = Intent().apply {
                putExtra(RESULT_KEY_MESSAGE_ID, state.selectedMessageId)
                putExtra(RESULT_KEY_THREAD_ID, state.selectedThreadId)
            }
            setResult(Activity.RESULT_OK, resultIntent)
            finish()
        }
    }

    private fun showInitial() {
        displayLoading(false)
        binding.messageSearchRecycler.visibility = View.GONE
        binding.emptyContainer.emptyListViewHeadline.text = getString(R.string.message_search_begin_typing)
        binding.emptyContainer.emptyListView.visibility = View.VISIBLE
    }

    private fun showEmpty() {
        displayLoading(false)
        binding.messageSearchRecycler.visibility = View.GONE
        binding.emptyContainer.emptyListViewHeadline.text = getString(R.string.message_search_begin_empty)
        binding.emptyContainer.emptyListView.visibility = View.VISIBLE
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_search, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        val menuItem = menu.findItem(R.id.action_search)
        searchView = menuItem.actionView as SearchView
        setupSearchView()
        menuItem.setOnActionExpandListener(object : MenuItem.OnActionExpandListener {
            override fun onMenuItemActionExpand(item: MenuItem): Boolean {
                searchView.requestFocus()
                return true
            }

            override fun onMenuItemActionCollapse(item: MenuItem): Boolean {
                onBackPressedDispatcher.onBackPressed()
                return false
            }
        })
        menuItem.expandActionView()
        return true
    }

    private fun setupSearchView() {
        searchView.queryHint = getString(R.string.message_search_hint)
        searchViewDisposable = observeSearchView(searchView)
            .debounce { query ->
                when {
                    TextUtils.isEmpty(query) -> Observable.empty()
                    else -> Observable.timer(
                        ConversationsListActivity.SEARCH_DEBOUNCE_INTERVAL_MS.toLong(),
                        TimeUnit.MILLISECONDS
                    )
                }
            }
            .distinctUntilChanged()
            .subscribeOn(Schedulers.io())
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe { newText -> viewModel.onQueryTextChange(newText) }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            android.R.id.home -> {
                onBackPressedDispatcher.onBackPressed()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }

    override fun onDestroy() {
        super.onDestroy()
        searchViewDisposable?.dispose()
    }

    companion object {
        private const val DATE_PICKER_TAG = "MessageSearchDatePicker"
        private const val DATE_PATTERN = "dd/MM/yyyy"

        /** The date picker returns midnight UTC of the picked day. */
        private fun pickerDate(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

        private fun toPickerMillis(seconds: Long): Long =
            localDate(seconds).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

        private fun localDate(seconds: Long): LocalDate =
            Instant.ofEpochSecond(seconds).atZone(ZoneId.systemDefault()).toLocalDate()

        private fun startOfDaySeconds(date: LocalDate): Long = date.atStartOfDay(ZoneId.systemDefault()).toEpochSecond()

        const val RESULT_KEY_MESSAGE_ID = "MessageSearchActivity.result.message"
        const val RESULT_KEY_THREAD_ID = "MessageSearchActivity.result.thread"
    }
}
