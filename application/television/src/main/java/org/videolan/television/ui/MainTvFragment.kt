/*
 * *************************************************************************
 *  MainTvFragment.kt
 * **************************************************************************
 *  Copyright © 2018-2019 VLC authors and VideoLAN
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 2 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program; if not, write to the Free Software
 *  Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston MA 02110-1301, USA.
 *  ***************************************************************************
 */

package org.videolan.television.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.core.content.ContextCompat
import androidx.leanback.app.BackgroundManager
import androidx.leanback.app.BrowseSupportFragment
import androidx.leanback.widget.*
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import org.videolan.medialibrary.MLServiceLocator
import org.videolan.libvlc.util.AndroidUtil
import org.videolan.medialibrary.interfaces.Medialibrary
import org.videolan.medialibrary.interfaces.media.MediaWrapper
import org.videolan.medialibrary.media.DummyItem
import org.videolan.resources.*
import org.videolan.television.ui.TvUtil.diffCallback
import org.videolan.television.ui.TvUtil.metadataDiffCallback
import org.videolan.television.ui.audioplayer.AudioPlayerActivity
import org.videolan.television.ui.browser.VerticalGridActivity
import org.videolan.television.ui.preferences.PreferencesActivity
import org.videolan.television.viewmodel.MainTvModel
import org.videolan.television.viewmodel.MainTvModel.Companion.getMainTvModel
import org.videolan.vlc.BuildConfig
import org.videolan.vlc.R
import org.videolan.vlc.RecommendationsService
//import org.videolan.vlc.donations.BillingStatus
//import org.videolan.vlc.donations.VLCBilling
import org.videolan.vlc.gui.helpers.UiTools.showDonations
import org.videolan.vlc.gui.video.VideoPlayerActivity
import org.videolan.vlc.reloadLibrary
import org.videolan.vlc.util.Permissions

private const val TAG = "VLC/MainTvFragment"
private const val FAVORITES_ROW_ID = 100L

class MainTvFragment : BrowseSupportFragment(), OnItemViewSelectedListener, OnItemViewClickedListener,
        View.OnClickListener {

    private var backgroundManager: BackgroundManager? = null
    private lateinit var rowsAdapter: ArrayObjectAdapter

    private lateinit var nowPlayingAdapter: ArrayObjectAdapter
    private lateinit var recentlyPlayedAdapter: ArrayObjectAdapter
    private lateinit var recentlyAddedAdapter: ArrayObjectAdapter
    private lateinit var videoAdapter: ArrayObjectAdapter
    private lateinit var categoriesAdapter: ArrayObjectAdapter
    private lateinit var historyAdapter: ArrayObjectAdapter
    private lateinit var playlistAdapter: ArrayObjectAdapter
    private lateinit var browserAdapter: ArrayObjectAdapter
    private lateinit var otherAdapter: ArrayObjectAdapter

    private lateinit var nowPlayingRow: ListRow
    private lateinit var recentlyPlayedRow: ListRow
    private lateinit var recentlyAdddedRow: ListRow
    private lateinit var videoRow: ListRow
    private lateinit var audioRow: ListRow
    private lateinit var historyRow: ListRow
    private lateinit var playlistRow: ListRow
    private val favoriteRows = LinkedHashMap<String, ListRow>()
    private var favoriteRowList: List<ListRow> = emptyList()
    private var nextFavoriteId = FAVORITES_ROW_ID
    private lateinit var browsersRow: ListRow
    private lateinit var miscRow: ListRow

    private var displayHistory = false
    private var displayPlaylist = false
    private var displayNowPlaying = false
    private var displayRecentlyPlayed = false
    private var displayRecentlyAdded = false
    private var selectedItem: Any? = null

    private var lines: Int = 2
    private var loadedLines = ArrayList<Long>()

    internal lateinit var model: MainTvModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Set display parameters for the BrowseFragment
        headersState = HEADERS_ENABLED
        title = getString(R.string.app_name)
        badgeDrawable = ContextCompat.getDrawable(requireContext(), R.drawable.icon)

        //Enable search feature only if we detect Google Play Services.
        if (AndroidDevices.hasPlayServices) {
            setOnSearchClickedListener(this)
            // set search icon color
            searchAffordanceColor = ContextCompat.getColor(requireContext(), R.color.orange600)
        }
        brandColor = ContextCompat.getColor(requireContext(), R.color.orange900)
        backgroundManager = BackgroundManager.getInstance(requireActivity()).apply { attach(requireActivity().window) }
        model = getMainTvModel()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireActivity()
        rowsAdapter = ArrayObjectAdapter(ListRowPresenter())
        // Now Playing
        nowPlayingAdapter = ArrayObjectAdapter(CardPresenter(ctx))
        val nowPlayingHeader = HeaderItem(HEADER_NOW_PLAYING, getString(R.string.music_now_playing))
        nowPlayingRow = ListRow(nowPlayingHeader, nowPlayingAdapter)
        //Recently played
        recentlyPlayedAdapter = ArrayObjectAdapter(MetadataCardPresenter(ctx))
        val recentlyPlayedHeader = HeaderItem(HEADER_RECENTLY_PLAYED, getString(R.string.recently_played))
        recentlyPlayedRow = ListRow(recentlyPlayedHeader, recentlyPlayedAdapter)
        //Recently added
        recentlyAddedAdapter = ArrayObjectAdapter(MetadataCardPresenter(ctx))
        val recentlyAddedHeader = HeaderItem(HEADER_RECENTLY_ADDED, getString(R.string.recently_added))
        recentlyAdddedRow = ListRow(recentlyAddedHeader, recentlyAddedAdapter)
        // Video
        videoAdapter = ArrayObjectAdapter(CardPresenter(ctx))
        val videoHeader = HeaderItem(0, getString(R.string.video))
        videoRow = ListRow(videoHeader, videoAdapter)
        // Audio
        categoriesAdapter = ArrayObjectAdapter(CardPresenter(ctx))
        val musicHeader = HeaderItem(HEADER_CATEGORIES, getString(R.string.audio))
        audioRow = ListRow(musicHeader, categoriesAdapter)
        //History

        // Playlists
        playlistAdapter = ArrayObjectAdapter(CardPresenter(ctx))
        val playlistHeader = HeaderItem(HEADER_PLAYLISTS, getString(R.string.playlists))
        playlistRow = ListRow(playlistHeader, playlistAdapter)
//        rowsAdapter.add(playlistRow)

        //Browser section
        browserAdapter = ArrayObjectAdapter(CardPresenter(ctx))
        val browserHeader = HeaderItem(HEADER_NETWORK, getString(R.string.browsing))
        browsersRow = ListRow(browserHeader, browserAdapter)
        //Misc. section
        otherAdapter = ArrayObjectAdapter(GenericCardPresenter(ctx))
        val miscHeader = HeaderItem(HEADER_MISC, getString(R.string.other))

        otherAdapter.add(GenericCardItem(ID_SETTINGS, getString(R.string.preferences), "", R.drawable.ic_menu_preferences_big, R.color.tv_card_content_dark))
        if (Permissions.canReadStorage(requireActivity())) otherAdapter.add(GenericCardItem(ID_REFRESH, getString(R.string.refresh), "", R.drawable.ic_menu_tv_scan, R.color.tv_card_content_dark))
        otherAdapter.add(GenericCardItem(ID_ABOUT_TV, getString(R.string.about), "${getString(R.string.app_name_full)} ${BuildConfig.VLC_VERSION_NAME}", R.drawable.ic_menu_info_big, R.color.tv_card_content_dark))
        val donateCard = GenericCardItem(ID_SPONSOR, getString(R.string.tip_jar), "", R.drawable.ic_donate_big, R.color.tv_card_content_dark)
//        VLCBilling.getInstance(requireActivity().application).addStatusListener {
//            manageDonationVisibility(donateCard)
//        }
        manageDonationVisibility(donateCard)
        miscRow = ListRow(miscHeader, otherAdapter)

        historyAdapter = ArrayObjectAdapter(CardPresenter(requireActivity(), fromHistory = true))
        val historyHeader = HeaderItem(HEADER_HISTORY, getString(R.string.history))
        historyRow = ListRow(historyHeader, historyAdapter)

        rowsAdapter.add(browsersRow)
        rowsAdapter.add(miscRow)
        adapter = rowsAdapter
        onItemViewClickedListener = this
        onItemViewSelectedListener = this
        // ViewModel setup
        registerDatasets()
    }

    private fun manageDonationVisibility(donateCard: GenericCardItem) {
        if (activity == null) return
        otherAdapter.remove(donateCard)
//        if (VLCBilling.getInstance(requireActivity().application).status != BillingStatus.FAILURE && VLCBilling.getInstance(requireActivity().application).skuDetails.isNotEmpty()) otherAdapter.add(1, donateCard)
    }

    private fun registerDatasets() {
        model.browsers.observe(requireActivity()) {
            val (favs, others) = it.partition { item -> (item as? MediaWrapper)?.hasFlag(FAVORITE_FLAG) == true }
            browserAdapter.setItems(others, diffCallback)
            val uris = favs.mapNotNull { f -> (f as? MediaWrapper)?.uri?.toString() }.toSet()
            favoriteRows.keys.retainAll(uris)
            favoriteRowList = favs.filterIsInstance<MediaWrapper>().map { fav ->
                val row = favoriteRows.getOrPut(fav.uri.toString()) {
                    ListRow(HeaderItem(nextFavoriteId++, fav.title), ArrayObjectAdapter(CardPresenter(requireActivity())))
                }
                loadFavoriteContent(fav, row.adapter as ArrayObjectAdapter)
                row
            }
            resetLines()
            addAndCheckLoadedLines(HEADER_NETWORK)
        }
        model.history.observe(requireActivity()) {
            displayHistory = it.isNotEmpty()
            if (it.isNotEmpty()) {
                historyAdapter.setItems(it, diffCallback)
            }
            resetLines()
            addAndCheckLoadedLines(HEADER_HISTORY)
        }

    }

    /**
     * Used for initial selection. Here we wait that all the lines have been loaded and when done, we force the selection to the first item
     * It's done that way to prevent the default selection that falls back to the first item that cannot be hidden (Videos lines)
     */
    private fun addAndCheckLoadedLines(header: Long) {
        if (!loadedLines.contains(header)) loadedLines.add(header)
        if (lines == loadedLines.size) {
            selectedPosition = 0
            lines = -1
        }
    }

    private fun resetLines() {
        val adapters = (listOf(historyRow) + favoriteRowList + listOf(browsersRow, miscRow)).filter {
            !(!displayHistory && it == historyRow)
        }
        var needToRefresh = false
        if (adapters.size != rowsAdapter.size()) needToRefresh = true else
            adapters.withIndex().forEach {
                if ((rowsAdapter.get(it.index) as ListRow).headerItem != it.value.headerItem) {
                    needToRefresh = true
                    return@forEach
                }
            }
        if (needToRefresh) rowsAdapter.setItems(adapters, TvUtil.listDiffCallback)
    }

    private val favoriteJobs = HashMap<String, Job>()

    private fun loadFavoriteContent(fav: MediaWrapper, adapter: ArrayObjectAdapter) {
        favoriteJobs[fav.uri.toString()]?.cancel()
        favoriteJobs[fav.uri.toString()] = lifecycleScope.launch {
            val dir = if (fav.uri.scheme == "file") fav.uri.path?.let { File(it) } else null
            // El disco lento puede tardar en responder: reintenta el listado unos segundos
            var files = withContext(Dispatchers.IO) { dir?.listFiles() }
            var attempts = 0
            while (dir != null && files.isNullOrEmpty() && attempts++ < 15) {
                if (attempts == 1) adapter.setItems(listOf(fav), diffCallback)
                delay(2000L)
                files = withContext(Dispatchers.IO) { dir.listFiles() }
            }
            val items = withContext(Dispatchers.IO) {
                val children = files?.filter { !it.name.startsWith(".") }
                    ?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
                    ?.mapNotNull { f ->
                        MLServiceLocator.getAbstractMediaWrapper(Uri.fromFile(f)).takeIf {
                            if (f.isDirectory) { it.type = MediaWrapper.TYPE_DIR; true }
                            else it.type == MediaWrapper.TYPE_VIDEO || it.type == MediaWrapper.TYPE_AUDIO
                        }
                    }
                if (children.isNullOrEmpty()) listOf(fav) else children
            }
            adapter.setItems(items, diffCallback)
        }
    }

    override fun onStart() {
        super.onStart()
        if (selectedItem is MediaWrapper) lifecycleScope.updateBackground(requireActivity(), backgroundManager, selectedItem)
        model.refresh()
    }

    override fun onStop() {
        super.onStop()
        if (AndroidDevices.isAndroidTv && !AndroidUtil.isOOrLater) requireActivity().startService(Intent(requireActivity(), RecommendationsService::class.java))
    }

    override fun onClick(v: View?) = requireActivity().startActivity(Intent(requireContext(), SearchActivity::class.java))

    fun showDetails(): Boolean {
        val media = selectedItem as? MediaWrapper
                ?: return false
        if (media.type != MediaWrapper.TYPE_DIR) return false
        val intent = Intent(requireActivity(), DetailsActivity::class.java)
        // pass the item information
        intent.putExtra(EXTRA_MEDIA, media)
        intent.putExtra(EXTRA_ITEM, MediaItemDetails(media.title, media.artist, media.album, media.location, media.artworkURL))
        startActivity(intent)
        return true
    }

    override fun onItemClicked(itemViewHolder: Presenter.ViewHolder?, item: Any?, rowViewHolder: RowPresenter.ViewHolder?, row: Row?) {
        val activity = requireActivity()
        when (row?.id) {
            HEADER_CATEGORIES -> {
                val intent = Intent(activity, VerticalGridActivity::class.java)
                intent.putExtra(MainTvActivity.BROWSER_TYPE, HEADER_CATEGORIES)
                intent.putExtra(CATEGORY, (item as DummyItem).id)
                activity.startActivity(intent)
            }
            HEADER_MISC -> {
                when ((item as GenericCardItem).id) {
                    ID_SETTINGS -> activity.startActivityForResult(Intent(activity, PreferencesActivity::class.java), ACTIVITY_RESULT_PREFERENCES)
                    ID_REFRESH -> {
                        if (!Medialibrary.getInstance().isWorking) {
                            requireActivity().reloadLibrary()
                        }
                    }
                    ID_ABOUT_TV -> activity.startActivity(Intent(activity, AboutActivity::class.java))
                    ID_SPONSOR -> activity.showDonations()
                }
            }
            HEADER_NOW_PLAYING -> {
                if ((item as DummyItem).id == CATEGORY_NOW_PLAYING) { //NOW PLAYING CARD
                    activity.startActivity(Intent(activity, AudioPlayerActivity::class.java))
                } else if (item.id == CATEGORY_NOW_PLAYING_PIP) { //NOW PLAYING CARD in PiP Mode
                    activity.startActivity(Intent(activity, VideoPlayerActivity::class.java))
                }
            }
            else -> {
                model.open(activity, item)
            }
        }
    }

    override fun onItemSelected(itemViewHolder: Presenter.ViewHolder?, item: Any?, rowViewHolder: RowPresenter.ViewHolder?, row: Row?) {
        selectedItem = item
        lifecycleScope.updateBackground(requireActivity(), backgroundManager, item)
    }
}
