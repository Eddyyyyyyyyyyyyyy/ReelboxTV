package com.reelix.app.ui.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.reelix.app.data.model.MediaDetail
import com.reelix.app.data.model.MediaItem
import com.reelix.app.data.source.CategoryContent
import com.reelix.app.data.source.HomeContent
import com.reelix.app.data.source.SourceManager
import com.reelix.app.data.source.jar.OnlineSearch
import com.reelix.app.data.source.online.OnlineCache
import com.reelix.app.data.source.online.OnlineCacheStore
import com.reelix.app.data.source.online.OnlineSiteSnapshot
import com.reelix.app.ui.screen.search.OnlineSearchUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ──────────────────────────────────────────────────────────
//  在线源浏览状态（搬自 ReelboxRoot remember 变量群）
// ──────────────────────────────────────────────────────────
data class OnlineBrowseState(
    /** 当前选中站点在列表里的下标（-1 = 尚未从缓存恢复） */
    val siteIndex: Int = -1,
    /** 当前选中站点的 key（stable 跨列表操作） */
    val siteKey: String = "",
    /** 当前站点的首页推荐与分类树 */
    val home: HomeContent? = null,
    /** 当前分类的内容（海报列表） */
    val category: CategoryContent? = null,
    /** 上次分类内容属于哪个站点（用来检测切站后的脏数据） */
    val categorySiteKey: String = "",
    /** 整个在线首页正在初始加载 */
    val loading: Boolean = false,
    /** 分类/推荐正在后台刷新 */
    val categoryLoading: Boolean = false,
    /** 分类内容（海报）正在后台刷新 */
    val contentLoading: Boolean = false,
    /** 首页数据来自磁盘快照（非首次加载） */
    val fromCache: Boolean = false,
    /** 加载失败原因 */
    val error: String? = null,
    /** 当前选中的分类 ID */
    val categoryId: String? = null,
    /** 已加载过的站点快照（用于在 SourceManager 就绪前先渲染） */
    val cachedSiteKeys: List<OnlineSiteSnapshot> = emptyList(),
    /** sourceManager 是否已经完成第一次就绪 */
    val stateSawReady: Boolean = false,
    /** 递增时强制跳过内存复用集、重新取网络 */
    val cacheTick: Int = 0,
)

data class OnlineDetailState(
    val detail: MediaDetail? = null,
    val loading: Boolean = false,
    val fromCache: Boolean = false,
)

/** 在线搜索与在线浏览（首页/分类/详情/搜索）的业务逻辑。
 *
 *  UI 层（`ReelboxRoot`）负责：
 *  - 焦点记忆 (`onlinePosterIndex`, `onlineBrowse`, `onlineViewRef`) ← 留在 Composable
 *  - `restoreOnlinePosterFocus` 标记 ← 留在 Composable（它联动 `restoreFocus()` 这个 View 操作）
 *
 *  本 ViewModel 负责：
 *  - 站点列表加载、切站、切分类、首页内容、分类内容
 *  - 在线搜索（`OnlineSearch.search`）
 *  - 在线详情（从 jar 异步拉）
 *  - 订阅 URL 变化后的自动重载
 */
class OnlineViewModel(app: Application) : AndroidViewModel(app) {

    // ★ 必须与 SourceManager、页面共用同一份 OnlineCache。
    //   各自 new 一份会出现内存目录不一致，首页快照被清掉。
    val onlineCache: OnlineCache = OnlineCache(OnlineCacheStore(app.applicationContext))
    val sourceManager: SourceManager = SourceManager(app.applicationContext, onlineCache)

    private val _browse = MutableStateFlow(OnlineBrowseState())
    val browse: StateFlow<OnlineBrowseState> = _browse.asStateFlow()

    private val _search = MutableStateFlow(OnlineSearchUiState())
    val search: StateFlow<OnlineSearchUiState> = _search.asStateFlow()

    private val _onlineDetail = MutableStateFlow(OnlineDetailState())
    val onlineDetail: StateFlow<OnlineDetailState> = _onlineDetail.asStateFlow()

    // 用于快速停止当前正在跑的首页/分类请求
    private var homeJob: Job? = null
    private var homeJobSiteKey: String = ""
    private var categoryJob: Job? = null

    // 内存复用集：本进程内已经取过的站点/分类，返回 tab 时不重复请求
    private val homeFetchedSites = mutableSetOf<String>()
    private val categoryFetched = mutableSetOf<String>()
    private var cacheTickSeen: Int = 0
    private var categoryTickSeen: Int = 0

    // ──────────────────────────────────────────────────────
    //  初始化：从磁盘恢复上次选择
    // ──────────────────────────────────────────────────────

    init {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { onlineCache.load() }
            if (!loaded) {
                withContext(Dispatchers.IO) { onlineCache.invalidateCorruptCache() }
            }
            sourceManager.restoreSitesCache()
            val cached = onlineCache.cachedSites().orEmpty()
            val remembered = onlineCache.cachedSelectedSiteKey()
            var siteIndex = -1
            var siteKey = ""
            var categoryId: String? = null
            var category: CategoryContent? = null
            var categorySiteKey = ""

            if (remembered.isNotBlank()) {
                val idx = cached.indexOfFirst { it.key == remembered }
                if (idx >= 0) siteIndex = idx
                siteKey = remembered
                val rememberedCat = onlineCache.cachedSelectedCategoryId()
                if (rememberedCat.isNotBlank()) {
                    categoryId = rememberedCat
                    category = onlineCache.cachedCategory(remembered, rememberedCat)?.data
                    categorySiteKey = remembered
                }
            }
            if (siteIndex < 0 && cached.isNotEmpty()) {
                siteIndex = 0
                siteKey = cached.first().key
            }
            _browse.update {
                it.copy(
                    cachedSiteKeys = cached,
                    siteIndex = siteIndex,
                    siteKey = siteKey,
                    categoryId = categoryId,
                    category = category,
                    categorySiteKey = categorySiteKey,
                    cacheTick = it.cacheTick + 1,
                )
            }
        }
    }

    // ──────────────────────────────────────────────────────
    //  响应 SourceManager 状态变化（MainActivity 调用）
    // ──────────────────────────────────────────────────────

    /** 当 sourceState 变为 Ready 时调用；确保第一次就绪时平滑切换缓存→实时站点列表。 */
    fun onSourceReady(sites: List<SourceManager.SiteEntry>) {
        val snapshots = sites.map { entry ->
            OnlineSiteSnapshot(
                key = entry.site.key,
                name = entry.site.name,
                type = entry.site.type,
                api = entry.site.api,
                ext = entry.site.ext,
                searchable = entry.site.searchable,
                fromJar = entry.fromJar,
            )
        }
        val cur = _browse.value
        if (cur.stateSawReady) {
            // 已就绪过：只更新快照列表（站点续集/刷新），不重置选择态
            _browse.update { it.copy(cachedSiteKeys = snapshots) }
            return
        }
        // 第一次就绪：用记忆的 key 对齐到实时站点列表
        val remembered = onlineCache.cachedSelectedSiteKey()
        val rememberedIndex = remembered.takeIf { it.isNotBlank() }
            ?.let { key -> sites.indexOfFirst { it.site.key == key } } ?: -1
        val newKey: String
        val newIndex: Int
        if (rememberedIndex >= 0) {
            newIndex = rememberedIndex
            newKey = remembered
            viewModelScope.launch(Dispatchers.IO) {
                onlineCache.putSites(snapshots, selectedKey = remembered)
            }
        } else {
            newIndex = 0
            newKey = sites.firstOrNull()?.site?.key.orEmpty()
        }
        _browse.update {
            it.copy(
                cachedSiteKeys = snapshots,
                siteIndex = newIndex,
                siteKey = newKey,
                stateSawReady = true,
                cacheTick = it.cacheTick + 1,
            )
        }
    }

    // ──────────────────────────────────────────────────────
    //  加载订阅
    // ──────────────────────────────────────────────────────

    private var loadedTvboxUrl = ""

    fun loadSubscription(url: String, sourceState: SourceManager.State) {
        if (url.isBlank()) return
        val firstLoad = loadedTvboxUrl.isBlank()
        val changed = url != loadedTvboxUrl
        loadedTvboxUrl = url
        if (!firstLoad && !changed && sourceState !is SourceManager.State.Idle) return

        viewModelScope.launch {
            if (firstLoad) {
                val usedCache = sourceManager.loadCachedConfigWithoutNetwork()
                if (usedCache && onlineCache.cachedSubscriptionSource() == url) return@launch
            }
            sourceManager.loadFromUrl(url)
        }
    }

    // ──────────────────────────────────────────────────────
    //  首页内容加载
    // ──────────────────────────────────────────────────────

    /**
     * 进入在线 tab / 切换站点 / cacheTick 变化时调用。
     * 对应原 `LaunchedEffect(dest, onlineSiteKey, sourceState, onlineCacheTick)` 的逻辑。
     */
    fun loadHome(sourceState: SourceManager.State) {
        val cur = _browse.value
        val forced = cur.cacheTick != cacheTickSeen
        if (forced) {
            cacheTickSeen = cur.cacheTick
            homeFetchedSites.clear()
            categoryFetched.clear()
        }

        val siteKey = cur.siteKey.ifBlank {
            cur.cachedSiteKeys.getOrNull(cur.siteIndex.coerceAtLeast(0))?.key.orEmpty()
        }
        if (siteKey.isBlank()) return

        // 先把磁盘快照渲染出来，不显示遮罩
        val cachedHome = onlineCache.cachedHomeFor(siteKey)
        if (cachedHome != null) {
            val storedCategory = cur.categoryId
                ?.takeIf { id -> cachedHome.data.categories.any { it.id == id } }
                ?: cachedHome.data.categories.firstOrNull()?.id
            val storedCategoryContent = storedCategory?.let { onlineCache.cachedCategory(siteKey, it)?.data }
            _browse.update {
                it.copy(
                    home = cachedHome.data,
                    fromCache = true,
                    loading = false,
                    categoryId = storedCategory,
                    category = storedCategoryContent,
                    categorySiteKey = if (storedCategoryContent != null) siteKey else it.categorySiteKey,
                    error = null,
                )
            }
        } else if (cur.home?.recommendations.isNullOrEmpty()) {
            _browse.update { it.copy(loading = true, error = null) }
        }

        val spider = sourceManager.find(siteKey)?.spider
        if (spider == null) {
            if (_browse.value.home?.recommendations.isNullOrEmpty()) {
                _browse.update { it.copy(loading = true) }
            }
            return
        }

        // 本进程内已取过且不是强制刷新 → 直接复用内存数据
        if (!forced && siteKey in homeFetchedSites && !_browse.value.home?.recommendations.isNullOrEmpty()) {
            _browse.update { it.copy(categoryLoading = false, loading = false) }
            return
        }

        // 同一个站点已有请求在跑 → 不重复发
        if (homeJob?.isActive == true && homeJobSiteKey == siteKey) return

        _browse.update { it.copy(categoryLoading = it.home != null) }

        val job = viewModelScope.launch {
            try {
                var home = _browse.value.home
                if (home == null) {
                    _browse.update { it.copy(categoryLoading = true) }
                    val started = System.currentTimeMillis()
                    home = runCatching { spider.home() }.getOrElse { e ->
                        Log.e("OnlineVM", "home failed site=$siteKey in ${System.currentTimeMillis()-started}ms: ${e.message}", e)
                        _browse.update { it.copy(error = e.message ?: "加载失败", categoryLoading = false, loading = false) }
                        return@launch
                    }
                    Log.i("OnlineVM", "home site=$siteKey in ${System.currentTimeMillis()-started}ms size=${home.recommendations.size}")
                    _browse.update { it.copy(home = home) }
                    homeFetchedSites += siteKey
                    withContext(Dispatchers.IO) { onlineCache.putHomeForSite(siteKey, home) }
                } else {
                    _browse.update { it.copy(categoryLoading = true) }
                    runCatching { spider.home() }.onSuccess { fresh ->
                        if (fresh.categories.isNotEmpty() || fresh.recommendations.isNotEmpty()) {
                            _browse.update { it.copy(home = fresh) }
                            homeFetchedSites += siteKey
                            withContext(Dispatchers.IO) { onlineCache.putHomeForSite(siteKey, fresh) }
                        }
                    }.onFailure {
                        Log.w("OnlineVM", "首页刷新失败，保留快照: ${it.message}")
                    }
                    _browse.update { it.copy(categoryLoading = false) }
                }

                val curState = _browse.value
                if (curState.categoryId == null ||
                    curState.home?.categories?.none { it.id == curState.categoryId } == true) {
                    val catId = home.categories.firstOrNull()?.id
                    if (catId != null) _browse.update { it.copy(categoryId = catId) }
                }
                _browse.update { it.copy(loading = false) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _browse.update { it.copy(error = _browse.value.error ?: (e.message ?: "加载失败")) }
            } finally {
                _browse.update { it.copy(categoryLoading = false, contentLoading = false, loading = false) }
            }
        }
        homeJob = job
        homeJobSiteKey = siteKey
    }

    // ──────────────────────────────────────────────────────
    //  分类内容加载
    // ──────────────────────────────────────────────────────

    /**
     * 进入在线 tab / 切分类 / cacheTick 变化时调用。
     * 对应原 `LaunchedEffect(dest, onlineSiteKey, onlineCategoryId, sourceState, onlineCacheTick)` 逻辑。
     */
    fun loadCategory() {
        val cur = _browse.value
        val catId = cur.categoryId ?: return
        val siteKey = cur.siteKey.ifBlank {
            cur.cachedSiteKeys.getOrNull(cur.siteIndex.coerceAtLeast(0))?.key.orEmpty()
        }
        if (siteKey.isBlank()) return

        val categoryKey = "$siteKey|$catId"
        val categoryCached = onlineCache.cachedCategory(siteKey, catId)
        val categoryForced = cur.cacheTick != categoryTickSeen
        if (categoryForced) categoryTickSeen = cur.cacheTick

        if (!categoryForced && categoryKey in categoryFetched) {
            categoryCached?.let { _browse.update { s -> s.copy(category = it.data) } }
            _browse.update { it.copy(contentLoading = false) }
            return
        }

        if (categoryCached != null) {
            _browse.update { it.copy(category = categoryCached.data, fromCache = true, contentLoading = false) }
        } else {
            _browse.update { it.copy(contentLoading = true) }
        }

        val spider = sourceManager.find(siteKey)?.spider ?: return
        categoryJob?.cancel()
        categoryJob = viewModelScope.launch {
            try {
                val fresh = runCatching { spider.category(catId) }.getOrNull()
                if (fresh != null && fresh.items.isNotEmpty()) {
                    categoryFetched += categoryKey
                    withContext(Dispatchers.IO) { onlineCache.putCategory(siteKey, catId, fresh) }
                }
                // 避免把已离开分类的响应覆盖当前显示
                if (fresh != null && _browse.value.categoryId == catId) {
                    _browse.update { it.copy(category = fresh) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("OnlineVM", "分类刷新失败，保留快照: ${e.message}")
            } finally {
                _browse.update { it.copy(contentLoading = false) }
            }
        }
    }

    // ──────────────────────────────────────────────────────
    //  切站
    // ──────────────────────────────────────────────────────

    fun selectSite(idx: Int, activeSites: List<SourceManager.SiteEntry>, cachedKeys: List<OnlineSiteSnapshot>) {
        val chosenKey = activeSites.getOrNull(idx)?.site?.key
            ?: cachedKeys.getOrNull(idx)?.key.orEmpty()
        if (chosenKey.isBlank() || chosenKey == _browse.value.siteKey) return

        homeJob?.cancel()
        categoryJob?.cancel()

        val snapshots = activeSites.map { entry ->
            OnlineSiteSnapshot(
                key = entry.site.key,
                name = entry.site.name,
                type = entry.site.type,
                api = entry.site.api,
                ext = entry.site.ext,
                searchable = entry.site.searchable,
                fromJar = entry.fromJar,
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            onlineCache.putSites(snapshots, selectedKey = chosenKey, selectedCategory = null)
        }

        val restored = onlineCache.cachedHomeFor(chosenKey)?.data
        val restoredCategoryId = restored?.categories?.firstOrNull()?.id
        val restoredCategory = restoredCategoryId?.let { onlineCache.cachedCategory(chosenKey, it)?.data }

        _browse.update {
            it.copy(
                siteIndex = idx,
                siteKey = chosenKey,
                error = null,
                home = restored,
                categoryId = restoredCategoryId,
                category = restoredCategory,
                categorySiteKey = if (restoredCategory != null) chosenKey else "",
                loading = restored == null,
                fromCache = restored != null,
                cachedSiteKeys = if (snapshots.isNotEmpty()) snapshots else it.cachedSiteKeys,
            )
        }
    }

    // ──────────────────────────────────────────────────────
    //  切分类
    // ──────────────────────────────────────────────────────

    fun selectCategory(cid: String) {
        categoryJob?.cancel()
        val siteKey = _browse.value.siteKey.ifBlank {
            _browse.value.cachedSiteKeys.getOrNull(_browse.value.siteIndex)?.key.orEmpty()
        }
        val cached = onlineCache.cachedCategory(siteKey, cid)?.data
        val hasHome = onlineCache.cachedHomeFor(siteKey)?.data?.recommendations?.isNotEmpty() == true ||
            _browse.value.home?.recommendations?.isNotEmpty() == true
        _browse.update {
            it.copy(
                categoryId = cid,
                category = cached,
                contentLoading = cached == null && !hasHome,
            )
        }
    }

    // ──────────────────────────────────────────────────────
    //  强制刷新（用户点重新加载按钮）
    // ──────────────────────────────────────────────────────

    fun forceRefresh() {
        _browse.update { it.copy(cacheTick = it.cacheTick + 1) }
    }

    // ──────────────────────────────────────────────────────
    //  在线详情
    // ──────────────────────────────────────────────────────

    /**
     * 进入详情页时调用（sourceKey + vodId 确定作品身份）。
     * 先恢复磁盘缓存，再异步拉新数据。
     */
    fun loadOnlineDetail(siteKey: String, vodId: String, sourceState: SourceManager.State) {
        // 切换作品先清掉旧详情
        val cur = _onlineDetail.value
        val sameWork = cur.detail?.item?.sourceKey == siteKey && cur.detail?.item?.sourceId == vodId
        if (!sameWork) {
            _onlineDetail.value = OnlineDetailState()
        }

        val cached = onlineCache.cachedDetail(siteKey, vodId)
        if (cached != null) {
            _onlineDetail.update { it.copy(detail = cached.data, fromCache = true, loading = it.detail == null) }
        } else {
            _onlineDetail.update { it.copy(loading = it.detail == null) }
        }

        val sites = (sourceState as? SourceManager.State.Ready)?.sites.orEmpty()
        val spider = sites.firstOrNull { it.site.key == siteKey }?.spider
            ?: sourceManager.find(siteKey)?.spider
        if (spider == null) {
            _onlineDetail.update { it.copy(loading = false) }
            return
        }

        viewModelScope.launch {
            runCatching { spider.detail(vodId) }
                .onSuccess { fresh ->
                    if (fresh?.routes?.any { r -> r.episodes.isNotEmpty() } == true) {
                        _onlineDetail.update { it.copy(detail = fresh, loading = false) }
                        onlineCache.putDetail(siteKey, vodId, fresh)
                    }
                }
                .onFailure {
                    Log.w("OnlineVM", "详情刷新失败，保留快照: ${it.message}")
                }
            _onlineDetail.update { it.copy(loading = false) }
        }
    }

    /** 切换/离开详情时清空 */
    fun clearOnlineDetail() {
        _onlineDetail.value = OnlineDetailState()
    }

    /** 换图后刷新详情里的封面（等价于原来 `onOnlineApplied` 回调里的 `onlineDetail = onlineDetail?.copy(...)` ） */
    fun refreshDetailArtwork(transform: (MediaItem) -> MediaItem) {
        _onlineDetail.update { state ->
            state.copy(
                detail = state.detail?.let { d ->
                    d.copy(item = transform(d.item))
                }
            )
        }
    }

    // ──────────────────────────────────────────────────────
    //  在线搜索
    // ──────────────────────────────────────────────────────

    private var searchJob: Job? = null

    fun searchOnline(keyword: String, sites: List<SourceManager.SiteEntry>, homeKey: String) {
        if (sites.isEmpty() || keyword.isBlank()) return
        searchJob?.cancel()
        _search.value = OnlineSearchUiState(running = true, keyword = keyword)
        searchJob = viewModelScope.launch {
            val res = OnlineSearch.search(sites, keyword, homeKey) { partial ->
                _search.update { it.copy(results = it.results + partial) }
            }
            _search.value = OnlineSearchUiState(running = false, results = res, keyword = keyword)
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _search.value = OnlineSearchUiState()
    }

    // ──────────────────────────────────────────────────────
    //  清理
    // ──────────────────────────────────────────────────────

    override fun onCleared() {
        super.onCleared()
        homeJob?.cancel()
        categoryJob?.cancel()
        searchJob?.cancel()
    }
}
