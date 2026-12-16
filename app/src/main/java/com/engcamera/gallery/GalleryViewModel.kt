package com.engcamera.gallery

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.engcamera.EngCameraApp
import com.engcamera.i18n.I18n
import com.engcamera.util.MediaSaver.MediaEntry
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal data class GalleryState(
    val album: Album = Album(),
    val loading: Boolean = true,
    val error: Boolean = false,
    val selecting: Boolean = false,
    val selected: Set<Uri> = emptySet(),
    val toast: String? = null,
    val copying: Pair<Int, Int>? = null,
) {
    fun selection() = selected.mapNotNull(album::entry)
}

internal class GalleryViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as EngCameraApp).container
    private val repo = container.repository
    val columns: StateFlow<Int> = repo.galleryColumns

    fun setColumns(n: Int) = repo.setGalleryColumns(n.coerceIn(3, 6))

    private val _state = MutableStateFlow(GalleryState())
    val state = _state.asStateFlow()

    private var all: List<MediaEntry>? = null
    private var access: GalleryAccess? = null
    private var query: Job? = null
    private var filtering: Job? = null
    private var filter = Filters()
    private var names = emptyList<String>()

    fun refresh(current: GalleryAccess, force: Boolean = false) {
        query?.cancel()
        if (access != current) {
            filtering?.cancel()
            all = null
            _state.update { GalleryState(copying = it.copying) }
        }
        access = current
        query =
            viewModelScope.launch {
                try {
                    val media =
                        withContext(Dispatchers.IO) { container.galleryIndex.load(current, force) }
                    val projects = repo.projects.value.projects.map { it.name }
                    if (
                        media === all &&
                            projects == names &&
                            !_state.value.error &&
                            !current.partial
                    )
                        return@launch
                    names = projects
                    all = media
                    showFilter(filter)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    _state.update { it.copy(loading = false, error = true) }
                }
            }
    }

    fun showFilter(next: Filters) {
        val media = all ?: return
        val changed = next != filter
        filter = next
        filtering?.cancel()
        filtering =
            viewModelScope.launch {
                val page = withContext(Dispatchers.Default) { buildAlbum(media, next, names) }
                _state.update { old ->
                    val kept =
                        if (changed) emptySet()
                        else old.selected.filterTo(linkedSetOf()) { it in page.positions }
                    old.copy(
                        album = page,
                        loading = false,
                        error = false,
                        selected = kept,
                        selecting =
                            !changed &&
                                old.selecting &&
                                page.items.isNotEmpty() &&
                                (kept.isNotEmpty() || old.selected.isEmpty()),
                    )
                }
            }
    }

    fun beginSelection() = _state.update { it.copy(selecting = true) }

    fun clearSelection() = _state.update { it.copy(selecting = false, selected = emptySet()) }

    fun toggle(uri: Uri) = mark(uri, uri !in state.value.selected)

    fun mark(uri: Uri, checked: Boolean) {
        _state.update { s ->
            if (uri !in s.album.positions || checked == (uri in s.selected)) s
            else
                s.copy(
                    selecting = true,
                    selected = if (checked) s.selected + uri else s.selected - uri,
                )
        }
    }

    fun toggleGroup(items: List<MediaEntry>) {
        if (items.isEmpty()) return
        _state.update { s ->
            val allSelected = items.all { it.uri in s.selected }
            val picked = LinkedHashSet(s.selected)
            for (item in items) {
                if (allSelected) picked.remove(item.uri)
                else if (item.uri in s.album.positions) picked.add(item.uri)
            }
            s.copy(selecting = true, selected = picked)
        }
    }

    fun message(text: String?) = _state.update { it.copy(toast = text) }

    fun deleteDirect(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val failed =
                withContext(Dispatchers.IO) {
                    val resolver = getApplication<Application>().contentResolver
                    uris.filter { uri ->
                        runCatching { resolver.delete(uri, null, null) }.getOrDefault(0) == 0
                    }
                }
            if (failed.isEmpty()) clearSelection()
            message(
                if (failed.isEmpty()) I18n.t("已删除 {n} 项").replace("{n}", "${uris.size}")
                else I18n.t("有 {n} 项删除失败").replace("{n}", "${failed.size}")
            )
            refresh(galleryAccess(getApplication()), force = true)
        }
    }

    private var exportJob: Job? = null

    fun cancelExport() = exportJob?.cancel()

    fun export(tree: Uri, items: List<MediaEntry>) {
        if (items.isEmpty() || exportJob?.isActive == true) return
        exportJob =
            viewModelScope.launch {
                _state.update { it.copy(copying = 0 to items.size) }
                try {
                    val success =
                        withContext(Dispatchers.IO) {
                            exportMedia(getApplication(), tree, items) { index ->
                                _state.update { it.copy(copying = index to items.size) }
                            }
                        }
                    message(
                        I18n.t("已导出 {n} 项，失败 {f} 项")
                            .replace("{n}", "$success")
                            .replace("{f}", "${items.size - success}")
                    )
                    if (success == items.size) clearSelection()
                } catch (e: CancellationException) {
                    message(I18n.t("已停止导出，已完成的文件保留"))
                    throw e
                } catch (_: Exception) {
                    message(I18n.t("导出失败，请检查目录和可用空间"))
                } finally {
                    _state.update { it.copy(copying = null) }
                }
            }
    }
}
