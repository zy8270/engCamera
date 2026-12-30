package com.engcamera.gallery

import android.app.Application
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.engcamera.EngCameraApp
import com.engcamera.i18n.I18n
import com.engcamera.util.MediaSaver
import com.engcamera.util.MediaSaver.MediaEntry
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal data class GalleryState(
    val album: Album = Album(),
    val loading: Boolean = true,
    val error: Boolean = false,
    val selecting: Boolean = false,
    val selected: Set<Uri> = emptySet(),
    val mediaWritePermission: MediaWritePermission? = null,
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

    private var folder: MediaSaver.SaveFolder? = null
    private var all: List<MediaEntry>? = null
    private var access: GalleryAccess? = null
    private var query: Job? = null
    private var filtering: Job? = null
    private var filter = Filters()
    private var names = emptyList<String>()

    fun refresh(current: GalleryAccess, force: Boolean = false) {
        query?.cancel()
        val scope = repo.galleryFolder()
        if (folder != scope) filter = Filters()
        if (access != current || folder != scope) {
            filtering?.cancel()
            all = null
            _state.update { GalleryState(copying = it.copying) }
        }
        folder = scope
        access = current
        query =
            viewModelScope.launch {
                try {
                    repo.loaded.first { it }
                    folder = repo.galleryFolder()
                    val media =
                        withContext(Dispatchers.IO) { container.galleryIndex.load(current, force, folder) }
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

    private var mediaWriteJob: Job? = null
    private var grant: CompletableDeferred<Boolean>? = null

    fun permissionLaunched() = _state.update { it.copy(mediaWritePermission = null) }

    fun resumeMediaWrite(ok: Boolean) {
        grant?.complete(ok)
    }

    private suspend fun awaitGrant(request: MediaWritePermission): Boolean {
        val result = CompletableDeferred<Boolean>()
        grant = result
        _state.update { it.copy(mediaWritePermission = request) }
        return try { result.await() } finally { grant = null }
    }

    fun rename(files: List<RenameFile>, options: BatchOptions?, batchSize: Int) {
        if (mediaWriteJob?.isActive == true) return
        val app = getApplication<Application>()
        mediaWriteJob = viewModelScope.launch {
            var count = 0
            try {
                if (Build.VERSION.SDK_INT < 29 &&
                    app.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
                        android.content.pm.PackageManager.PERMISSION_GRANTED &&
                    !awaitGrant(MediaWritePermission(null))) return@launch

                for ((index, file) in files.withIndex()) {
                    suspend fun write() = withContext(Dispatchers.IO) { file.applyTo(app) }
                    val ok = try {
                        write()
                    } catch (e: SecurityException) {
                        val sender = when {
                            Build.VERSION.SDK_INT >= 30 -> MediaStore.createWriteRequest(
                                app.contentResolver, files.drop(index).take(2000).map { it.item.uri }
                            ).intentSender
                            Build.VERSION.SDK_INT == 29 && e is android.app.RecoverableSecurityException ->
                                e.userAction.actionIntent.intentSender
                            else -> throw e
                        }
                        if (!awaitGrant(MediaWritePermission(sender))) break
                        write()
                    }
                    if (ok) count++
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Report partial completion even if a provider stops the batch.
            } finally {
                if (count == files.size) {
                    if (files.isNotEmpty()) options?.save(app, batchSize)
                    clearSelection()
                }
                message(if (count == files.size) I18n.t("重命名完成") else
                    I18n.t("有 {n} 项未按指定名称重命名，请检查权限或重名文件")
                        .replace("{n}", (files.size - count).toString()))
                refresh(galleryAccess(app), force = true)
            }
        }
    }
    fun deleteDirect(uris: List<Uri>) {
        if (uris.isEmpty() || mediaWriteJob?.isActive == true) return
        mediaWriteJob = viewModelScope.launch {
            val resolver = getApplication<Application>().contentResolver
            var deleted = 0
            for (uri in uris) {
                suspend fun remove() = withContext(Dispatchers.IO) { resolver.delete(uri, null, null) > 0 }
                try {
                    val ok = try {
                        remove()
                    } catch (e: SecurityException) {
                        // Android 10 grants access to a single item. Retry only that item, once.
                        if (Build.VERSION.SDK_INT != 29 || e !is android.app.RecoverableSecurityException) throw e
                        if (!awaitGrant(MediaWritePermission(e.userAction.actionIntent.intentSender))) break
                        remove()
                    }
                    if (ok) deleted++
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("Gallery", "Delete failed", e)
                }
            }
            val failed = uris.size - deleted
            if (failed == 0) clearSelection()
            message(
                if (failed == 0) I18n.t("已删除 {n} 项").replace("{n}", "${uris.size}")
                else I18n.t("有 {n} 项删除失败").replace("{n}", failed.toString())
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
