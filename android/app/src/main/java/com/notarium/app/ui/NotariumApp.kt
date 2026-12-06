package com.notarium.app.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.notarium.app.R
import com.notarium.app.data.model.AppScreen
import com.notarium.app.data.model.AppVersionInfo
import com.notarium.app.data.model.Chapter
import com.notarium.app.data.model.NotariumThemeMode
import com.notarium.app.data.model.Page
import com.notarium.app.data.model.PageType
import com.notarium.app.data.model.SyncStatus
import com.notarium.app.data.model.WrappedPage
import com.notarium.app.data.sync.VaultConfig
import com.notarium.app.ui.theme.LocalNotariumPalette
import com.notarium.app.ui.theme.NotariumTheme
import com.notarium.app.ui.theme.paletteFor
import java.time.LocalDate

private sealed class SheetTarget {
    data class ChapterMenu(val chapterId: String) : SheetTarget()
    data class PageMenu(val chapterId: String, val pageId: String) : SheetTarget()
}

private data class ConfirmState(
    val title: String,
    val message: String,
    val onConfirm: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotariumApp(viewModel: NotariumViewModel) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    NotariumTheme(mode = uiState.data.theme, uiScale = uiState.uiScale) {
        val palette = LocalNotariumPalette.current
        val snackbarHostState = remember { SnackbarHostState() }

        var showNewChapterBox by remember { mutableStateOf(false) }
        var newChapterTitle by remember { mutableStateOf("") }
        var sheetTarget by remember { mutableStateOf<SheetTarget?>(null) }
        var confirmState by remember { mutableStateOf<ConfirmState?>(null) }
        var renameChapterTarget by remember { mutableStateOf<Chapter?>(null) }
        var renameChapterInput by remember { mutableStateOf("") }
        var copyPageTarget by remember { mutableStateOf<Pair<String, Page>?>(null) }
        var copyDestinationChapterId by remember { mutableStateOf<String?>(null) }
        var exportImportFeedback by remember { mutableStateOf<String?>(null) }

        val exportLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) { uri: Uri? ->
            if (uri != null) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(viewModel.exportJsonString().toByteArray(Charsets.UTF_8))
                    }
                    exportImportFeedback = "Záloha JSON byla úspěšně uložena."
                }.onFailure {
                    exportImportFeedback = "Chyba při ukládání zálohy."
                }
            }
        }

        val importLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri: Uri? ->
            if (uri != null) {
                runCatching {
                    val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("Prázdný soubor")
                    viewModel.importJsonString(content).getOrThrow()
                    exportImportFeedback = "Data byla úspěšně importována."
                }.onFailure {
                    exportImportFeedback = "Chyba: Neplatný formát JSON zálohy."
                }
            }
        }

        LaunchedEffect(uiState.feedbackMessage) {
            uiState.feedbackMessage?.let {
                snackbarHostState.showSnackbar(it)
                viewModel.clearFeedback()
            }
        }

        BackHandler(
            enabled = showNewChapterBox || uiState.screen != AppScreen.CHAPTERS
        ) {
            if (showNewChapterBox) {
                newChapterTitle = ""
                showNewChapterBox = false
            } else if (uiState.screen == AppScreen.EDITOR || uiState.screen == AppScreen.PAGES) {
                viewModel.navigateBack()
            } else {
                viewModel.navigateTo(AppScreen.CHAPTERS)
            }
        }

        Scaffold(
            containerColor = palette.cream,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                NotariumTopBar(
                    uiState = uiState,
                    onBack = { viewModel.navigateBack() },
                    onTogglePinPage = { cid, pid -> viewModel.togglePinPage(cid, pid) },
                    onOpenChapterMenu = { id -> sheetTarget = SheetTarget.ChapterMenu(id) },
                    onOpenPageMenu = { cid, pid -> sheetTarget = SheetTarget.PageMenu(cid, pid) }
                )
            },
            bottomBar = {
                NotariumBottomBar(
                    uiState = uiState,
                    onSelect = { screen ->
                        showNewChapterBox = false
                        viewModel.navigateTo(screen)
                    }
                )
            },
            floatingActionButton = {
                if (!uiState.isEditingLocked && (uiState.screen == AppScreen.CHAPTERS || uiState.screen == AppScreen.PAGES)) {
                    FloatingActionButton(
                        onClick = {
                            if (uiState.screen == AppScreen.CHAPTERS) {
                                showNewChapterBox = true
                            } else {
                                viewModel.createPageInActiveChapter()
                            }
                        },
                        containerColor = palette.accent,
                        contentColor = Color.White,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.testTag("fab_add")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Přidat")
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .background(palette.cream)
            ) {
                when (uiState.screen) {
                    AppScreen.CHAPTERS -> ChaptersScreen(
                        chapters = uiState.data.chapters,
                        syncStatus = uiState.syncStatus,
                        isEditingLocked = uiState.isEditingLocked,
                        initialVaultRepo = uiState.vaultRepo,
                        syncMessage = uiState.syncMessage,
                        showNewChapterBox = showNewChapterBox,
                        newChapterTitle = newChapterTitle,
                        onNewChapterTitleChange = { newChapterTitle = it },
                        onCancelNewChapter = {
                            newChapterTitle = ""
                            showNewChapterBox = false
                        },
                        onCreateChapter = {
                            viewModel.createChapter(newChapterTitle)
                            newChapterTitle = ""
                            showNewChapterBox = false
                        },
                        onConnectVault = { repo, token, passphrase ->
                            viewModel.connectVault(repo, token, passphrase, rollbackOnFailure = true)
                        },
                        onStartWithoutCloud = {
                            confirmState = ConfirmState(
                                title = "Začít s novou prázdnou databází?",
                                message = "Editace bude odemčena bez stažení zálohy. Pokud později připojíte šifrovaný GitHub trezor dříve, než vytvoříte poznámky, cloudová záloha bude i tak upřednostněna.",
                                onConfirm = { viewModel.unlockWithoutCloud() }
                            )
                        },
                        onRefresh = { viewModel.syncNow(manual = true) },
                        onChapterClick = { viewModel.openChapter(it) },
                        onChapterMenuClick = { sheetTarget = SheetTarget.ChapterMenu(it) }
                    )

                    AppScreen.PAGES -> PagesScreen(
                        chapter = uiState.activeChapter,
                        isRefreshing = uiState.syncStatus == SyncStatus.SYNCING,
                        onRefresh = { viewModel.syncNow(manual = true) },
                        onPageClick = { viewModel.openPage(it) },
                        onPageMenuClick = { cid, pid -> sheetTarget = SheetTarget.PageMenu(cid, pid) }
                    )

                    AppScreen.EDITOR -> EditorScreen(
                        page = uiState.activePage,
                        syncStatus = uiState.syncStatus,
                        onTitleChange = { viewModel.updateActivePageTitle(it) },
                        onContentChange = { viewModel.updateActivePageContent(it) },
                        onTypeChange = { viewModel.setActivePageType(it) },
                        onAddTodo = { viewModel.addTodoToActivePage(it) },
                        onToggleTodo = { viewModel.toggleTodo(it) },
                        onTodoTextChange = { id, text -> viewModel.updateTodoText(id, text) },
                        onMoveTodo = { id, delta -> viewModel.moveTodo(id, delta) },
                        onDeleteTodo = { viewModel.deleteTodo(it) }
                    )

                    AppScreen.ARCHIVE -> ArchiveScreen(
                        archivedChapters = uiState.data.archivedChapters,
                        archivedPages = uiState.data.archivedPages,
                        isRefreshing = uiState.syncStatus == SyncStatus.SYNCING,
                        onRefresh = { viewModel.syncNow(manual = true) },
                        onRestoreChapter = { viewModel.restoreArchivedChapter(it) },
                        onTrashChapter = { viewModel.moveArchivedChapterToTrash(it) },
                        onRestorePage = { viewModel.restoreArchivedPage(it) },
                        onTrashPage = { viewModel.moveArchivedPageToTrash(it) }
                    )

                    AppScreen.TRASH -> TrashScreen(
                        trashedChapters = uiState.data.trashedChapters,
                        trashedPages = uiState.data.trashedPages,
                        isRefreshing = uiState.syncStatus == SyncStatus.SYNCING,
                        onRefresh = { viewModel.syncNow(manual = true) },
                        onRestoreChapter = { viewModel.restoreTrashedChapter(it) },
                        onDeleteChapter = { chap ->
                            confirmState = ConfirmState(
                                title = "Smazat kapitolu „${chap.title}“?",
                                message = "Tuto akci nelze vrátit.",
                                onConfirm = { viewModel.deleteTrashedChapterPermanently(chap.id) }
                            )
                        },
                        onRestorePage = { viewModel.restoreTrashedPage(it) },
                        onDeletePage = { entry ->
                            confirmState = ConfirmState(
                                title = "Smazat poznámku „${entry.page.title.ifBlank { "Bez názvu" }}“?",
                                message = "Poznámka bude trvale odstraněna.",
                                onConfirm = { viewModel.deleteTrashedPagePermanently(entry.id) }
                            )
                        },
                        onEmptyTrash = {
                            confirmState = ConfirmState(
                                title = "Vysypat koš?",
                                message = "Všechny položky v koši budou trvale smazány.",
                                onConfirm = { viewModel.emptyTrash() }
                            )
                        }
                    )

                    AppScreen.SETTINGS -> SettingsScreen(
                        uiState = uiState,
                        feedback = exportImportFeedback,
                        onSelectTheme = { viewModel.selectTheme(it) },
                        onUiScaleChange = { viewModel.setUiScale(it) },
                        onConnectVault = { repo, token, passphrase ->
                            viewModel.connectVault(repo, token, passphrase, rollbackOnFailure = false)
                        },
                        onDisconnectVault = { viewModel.disconnectVault() },
                        onSyncNow = { viewModel.syncNow(manual = true) },
                        onExportJson = {
                            val fileName = "notarium-zaloha-${LocalDate.now()}.json"
                            exportLauncher.launch(fileName)
                        },
                        onImportJson = {
                            importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                        }
                    )
                }
            }
        }

        // --- KONTEXTOVÝ BOTTOM SHEET ---
        sheetTarget?.let { target ->
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { sheetTarget = null },
                sheetState = sheetState,
                containerColor = palette.cream
            ) {
                when (target) {
                    is SheetTarget.ChapterMenu -> {
                        val idx = uiState.data.chapters.indexOfFirst { it.id == target.chapterId }
                        val chap = uiState.data.chapters.getOrNull(idx)
                        if (chap != null) {
                            BottomSheetContent(
                                title = chap.title,
                                subtitle = "Akce s kapitolou",
                                onClose = { sheetTarget = null }
                            ) {
                                SheetActionItem(
                                    icon = Icons.Default.Edit,
                                    label = "Přejmenovat kapitolu",
                                    onClick = {
                                        sheetTarget = null
                                        renameChapterTarget = chap
                                        renameChapterInput = chap.title
                                    }
                                )
                                SheetActionItem(
                                    icon = Icons.Default.ArrowUpward,
                                    label = "Posunout výše",
                                    enabled = idx > 0,
                                    onClick = {
                                        sheetTarget = null
                                        viewModel.moveChapter(chap.id, -1)
                                    }
                                )
                                SheetActionItem(
                                    icon = Icons.Default.ArrowDownward,
                                    label = "Posunout níže",
                                    enabled = idx < uiState.data.chapters.lastIndex,
                                    onClick = {
                                        sheetTarget = null
                                        viewModel.moveChapter(chap.id, 1)
                                    }
                                )
                                SheetActionItem(
                                    icon = Icons.Default.Archive,
                                    label = "Přesunout kapitolu do archivu",
                                    onClick = {
                                        sheetTarget = null
                                        viewModel.archiveChapter(chap.id)
                                    }
                                )
                                SheetActionItem(
                                    icon = Icons.Default.Delete,
                                    label = "Přesunout kapitolu do koše",
                                    danger = true,
                                    onClick = {
                                        sheetTarget = null
                                        viewModel.trashChapter(chap.id)
                                    }
                                )
                            }
                        }
                    }

                    is SheetTarget.PageMenu -> {
                        val chap = uiState.data.chapters.firstOrNull { it.id == target.chapterId }
                        val idx = chap?.pages?.indexOfFirst { it.id == target.pageId } ?: -1
                        val page = chap?.pages?.getOrNull(idx)
                        if (chap != null && page != null) {
                            val hasPinnedFirst = chap.pages.firstOrNull()?.pinned == true
                            BottomSheetContent(
                                title = page.title.ifBlank { "Bez názvu" },
                                subtitle = "Kapitola: ${chap.title}",
                                onClose = { sheetTarget = null }
                            ) {
                                SheetActionItem(
                                    icon = if (page.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                    label = if (page.pinned) "Odepnout z první pozice" else "Připnout navrch (Pin up)",
                                    accent = true,
                                    onClick = {
                                        sheetTarget = null
                                        viewModel.togglePinPage(chap.id, page.id)
                                    }
                                )
                                SheetActionItem(
                                    icon = Icons.Default.ArrowUpward,
                                    label = "Posunout výše",
                                    enabled = !page.pinned && idx > (if (hasPinnedFirst) 1 else 0),
                                    onClick = {
                                        sheetTarget = null
                                        viewModel.movePage(chap.id, page.id, -1)
                                    }
                                )
                                SheetActionItem(
                                    icon = Icons.Default.ArrowDownward,
                                    label = "Posunout níže",
                                    enabled = !page.pinned && idx < chap.pages.lastIndex,
                                    onClick = {
                                        sheetTarget = null
                                        viewModel.movePage(chap.id, page.id, 1)
                                    }
                                )
                                SheetActionItem(
                                    icon = Icons.Default.ContentCopy,
                                    label = "Zkopírovat do vybrané kapitoly",
                                    accent = true,
                                    onClick = {
                                        sheetTarget = null
                                        copyPageTarget = chap.id to page
                                        copyDestinationChapterId = chap.id
                                    }
                                )
                                SheetActionItem(
                                    icon = Icons.Default.Archive,
                                    label = "Přesunout do archivu",
                                    onClick = {
                                        sheetTarget = null
                                        viewModel.archivePage(chap.id, page.id)
                                    }
                                )
                                SheetActionItem(
                                    icon = Icons.Default.Delete,
                                    label = "Přesunout do koše",
                                    danger = true,
                                    onClick = {
                                        sheetTarget = null
                                        viewModel.trashPage(chap.id, page.id)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // --- DIALOG PŘEJMENOVÁNÍ KAPITOLY ---
        renameChapterTarget?.let { chap ->
            AlertDialog(
                onDismissRequest = { renameChapterTarget = null },
                containerColor = palette.cream,
                title = { Text("Přejmenovat kapitolu", fontWeight = FontWeight.Bold, color = palette.textPrimary) },
                text = {
                    OutlinedTextField(
                        value = renameChapterInput,
                        onValueChange = { renameChapterInput = it },
                        singleLine = true,
                        label = { Text("Název kapitoly") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("rename_chapter_field")
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            viewModel.renameChapter(chap.id, renameChapterInput)
                            renameChapterTarget = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
                    ) { Text("Uložit") }
                },
                dismissButton = {
                    TextButton(onClick = { renameChapterTarget = null }) { Text("Zrušit", color = palette.textMuted) }
                }
            )
        }

        // --- DIALOG ZKOPÍROVÁNÍ STRÁNKY ---
        copyPageTarget?.let { (srcChapId, page) ->
            AlertDialog(
                onDismissRequest = { copyPageTarget = null },
                containerColor = palette.cream,
                title = { Text("Zkopírovat stránku", fontWeight = FontWeight.Bold, color = palette.textPrimary) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Vyberte cílovou kapitolu pro „${page.title.ifBlank { "Bez názvu" }}“:",
                            fontSize = 13.sp,
                            color = palette.textMuted
                        )
                        Spacer(Modifier.height(6.dp))
                        uiState.data.chapters.forEach { targetChap ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { copyDestinationChapterId = targetChap.id }
                                    .padding(vertical = 4.dp)
                            ) {
                                RadioButton(
                                    selected = copyDestinationChapterId == targetChap.id,
                                    onClick = { copyDestinationChapterId = targetChap.id },
                                    colors = RadioButtonDefaults.colors(selectedColor = palette.accent)
                                )
                                Text(
                                    text = targetChap.title,
                                    color = palette.textPrimary,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val dest = copyDestinationChapterId ?: srcChapId
                            viewModel.copyPage(srcChapId, page.id, dest)
                            copyPageTarget = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
                    ) { Text("Zkopírovat") }
                },
                dismissButton = {
                    TextButton(onClick = { copyPageTarget = null }) { Text("Zrušit", color = palette.textMuted) }
                }
            )
        }

        // --- POTVRZOVACÍ DIALOG ---
        confirmState?.let { confirm ->
            AlertDialog(
                onDismissRequest = { confirmState = null },
                containerColor = palette.cream,
                title = { Text(confirm.title, fontWeight = FontWeight.Bold, color = palette.textPrimary) },
                text = { Text(confirm.message, color = palette.textMuted) },
                confirmButton = {
                    Button(
                        onClick = {
                            confirm.onConfirm()
                            confirmState = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.danger)
                    ) { Text("Potvrdit") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmState = null }) { Text("Zrušit", color = palette.textMuted) }
                }
            )
        }
    }
}

@Composable
private fun NotariumTopBar(
    uiState: NotariumUiState,
    onBack: () -> Unit,
    onTogglePinPage: (String, String) -> Unit,
    onOpenChapterMenu: (String) -> Unit,
    onOpenPageMenu: (String, String) -> Unit
) {
    val palette = LocalNotariumPalette.current
    val showBack = uiState.screen == AppScreen.PAGES || uiState.screen == AppScreen.EDITOR

    val subtitle: String? = when (uiState.screen) {
        AppScreen.PAGES -> "Notarium"
        AppScreen.EDITOR -> uiState.activeChapter?.title
        else -> null
    }

    val title: String = when (uiState.screen) {
        AppScreen.CHAPTERS -> "Notarium"
        AppScreen.PAGES -> uiState.activeChapter?.title ?: "Kapitoly"
        AppScreen.EDITOR -> uiState.activePage?.title?.ifBlank { "Bez názvu" } ?: "Bez názvu"
        AppScreen.ARCHIVE -> "Archiv"
        AppScreen.TRASH -> "Koš"
        AppScreen.SETTINGS -> "Nastavení"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.beige)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                if (showBack) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("top_back_btn")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Zpět",
                            tint = palette.textPrimary
                        )
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, palette.sand),
                        color = palette.beige,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.notarium_logo),
                            contentDescription = "Notarium logo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                }

                Column(modifier = Modifier.weight(1f)) {
                    if (subtitle != null) {
                        Text(
                            text = if (uiState.screen == AppScreen.EDITOR) "$subtitle >" else subtitle,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("top_bar_subtitle")
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = title,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .testTag("top_bar_title")
                        )
                        if (uiState.screen == AppScreen.CHAPTERS) {
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = "v${AppVersionInfo.NAME}",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textMuted,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(palette.cream)
                                    .border(1.dp, palette.sand, RoundedCornerShape(999.dp))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                                    .testTag("app_version_badge")
                            )
                        }
                    }
                }
            }

            if (uiState.screen == AppScreen.PAGES && uiState.activeChapter != null) {
                IconButton(
                    onClick = { onOpenChapterMenu(uiState.activeChapter!!.id) },
                    modifier = Modifier.testTag("top_bar_more")
                ) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Možnosti kapitoly", tint = palette.textMuted)
                }
            } else if (uiState.screen == AppScreen.EDITOR && uiState.activeChapter != null && uiState.activePage != null) {
                val activePage = uiState.activePage!!
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { onTogglePinPage(uiState.activeChapter!!.id, activePage.id) },
                        modifier = Modifier.testTag("top_bar_pin_btn")
                    ) {
                        Icon(
                            imageVector = if (activePage.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                            contentDescription = if (activePage.pinned) "Odepnout poznámku" else "Připnout poznámku navrch",
                            tint = if (activePage.pinned) palette.accent else palette.textMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = { onOpenPageMenu(uiState.activeChapter!!.id, activePage.id) },
                        modifier = Modifier.testTag("top_bar_more")
                    ) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Možnosti stránky", tint = palette.textMuted)
                    }
                }
            }
        }
        HorizontalDivider(color = palette.sand, thickness = 1.dp)
    }
}

@Composable
private fun NotariumBottomBar(
    uiState: NotariumUiState,
    onSelect: (AppScreen) -> Unit
) {
    val palette = LocalNotariumPalette.current
    val items = listOf(
        Triple(AppScreen.CHAPTERS, "Kapitoly", Icons.Default.Folder),
        Triple(AppScreen.ARCHIVE, "Archiv", Icons.Default.Archive),
        Triple(AppScreen.TRASH, "Koš", Icons.Default.Delete),
        Triple(AppScreen.SETTINGS, "Nastavení", Icons.Default.Settings)
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.beige)
            .navigationBarsPadding()
    ) {
        HorizontalDivider(color = palette.sand, thickness = 1.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            items.forEach { (target, label, icon) ->
                val active = (target == AppScreen.CHAPTERS && uiState.screen in listOf(AppScreen.CHAPTERS, AppScreen.PAGES, AppScreen.EDITOR))
                    || uiState.screen == target
                val badgeCount = when (target) {
                    AppScreen.ARCHIVE -> uiState.archiveCount
                    AppScreen.TRASH -> uiState.trashCount
                    else -> 0
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (active) palette.cream else Color.Transparent)
                        .clickable { onSelect(target) }
                        .padding(vertical = 6.dp)
                        .testTag("nav_${target.name.lowercase()}")
                ) {
                    BadgedBox(
                        badge = {
                            if (badgeCount > 0) {
                                Badge(containerColor = palette.accent, contentColor = Color.White) {
                                    Text("$badgeCount", fontSize = 9.sp)
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = label,
                            tint = if (active) palette.accent else palette.textMuted,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (active) palette.accent else palette.textMuted,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotariumPullToRefresh(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    content: @Composable () -> Unit
) {
    val palette = LocalNotariumPalette.current
    val state = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        state = state,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = state,
                isRefreshing = isRefreshing,
                containerColor = palette.surface,
                color = palette.accent,
                modifier = Modifier.align(Alignment.TopCenter)
            )
        },
        modifier = Modifier
            .fillMaxSize()
            .testTag("pull_to_refresh_box")
    ) {
        content()
    }
}

@Composable
private fun ChaptersScreen(
    chapters: List<Chapter>,
    syncStatus: SyncStatus,
    isEditingLocked: Boolean,
    initialVaultRepo: String,
    syncMessage: String?,
    showNewChapterBox: Boolean,
    newChapterTitle: String,
    onNewChapterTitleChange: (String) -> Unit,
    onCancelNewChapter: () -> Unit,
    onCreateChapter: () -> Unit,
    onConnectVault: (String, String, String) -> Unit,
    onStartWithoutCloud: () -> Unit,
    onRefresh: () -> Unit,
    onChapterClick: (String) -> Unit,
    onChapterMenuClick: (String) -> Unit
) {
    val palette = LocalNotariumPalette.current

    if (isEditingLocked) {
        var gateRepo by remember(initialVaultRepo) { mutableStateOf(initialVaultRepo.ifBlank { VaultConfig.DEFAULT_REPO }) }
        var gateToken by remember { mutableStateOf("") }
        var gatePassphrase by remember { mutableStateOf("") }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = palette.surface,
                border = BorderStroke(1.dp, palette.sand),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.beige)
                    ) {
                        Icon(
                            Icons.Default.Lock,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Text(
                        text = "Nové zařízení – připojte šifrovaný trezor",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "Lokální databáze je prázdná. Aby nedošlo k přepsání vaší zálohy na GitHubu, je editace uzamčena do stažení a rozšifrování trezoru (AES-256-GCM).",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = palette.textMuted
                    )
                    OutlinedTextField(
                        value = gateRepo,
                        onValueChange = { gateRepo = it },
                        singleLine = true,
                        label = { Text("GitHub repozitář") },
                        placeholder = { Text(VaultConfig.DEFAULT_REPO) },
                        modifier = Modifier.fillMaxWidth().testTag("gate_repo_input")
                    )
                    OutlinedTextField(
                        value = gateToken,
                        onValueChange = { gateToken = it },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        label = { Text("GitHub Personal Access Token") },
                        placeholder = { Text("github_pat_...") },
                        modifier = Modifier.fillMaxWidth().testTag("gate_token_input")
                    )
                    OutlinedTextField(
                        value = gatePassphrase,
                        onValueChange = { gatePassphrase = it },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        label = { Text("Šifrovací heslo (E2EE)") },
                        modifier = Modifier.fillMaxWidth().testTag("gate_passphrase_input")
                    )
                    Button(
                        onClick = { onConnectVault(gateRepo, gateToken, gatePassphrase) },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("gate_connect_vault_btn")
                    ) {
                        Text("Připojit trezor a stáhnout zálohu", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = onStartWithoutCloud,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, palette.sand),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.textPrimary),
                        modifier = Modifier.fillMaxWidth().testTag("gate_start_local_btn")
                    ) {
                        Text("Nemám zálohu – začít s prázdnou databází", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                    syncMessage?.let {
                        Text(it, fontSize = 11.sp, color = palette.textMuted)
                    }
                }
            }
        }
        return
    }

    NotariumPullToRefresh(
        isRefreshing = syncStatus == SyncStatus.SYNCING,
        onRefresh = onRefresh
    ) {
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "VAŠE KAPITOLY",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp,
                    color = palette.textMuted
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(palette.beige)
                        .border(1.dp, palette.sand, RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(
                                when (syncStatus) {
                                    SyncStatus.OFFLINE -> palette.warning
                                    SyncStatus.SYNCING -> palette.accent
                                    SyncStatus.SYNCED -> palette.success
                                }
                            )
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = when (syncStatus) {
                            SyncStatus.OFFLINE -> "Offline"
                            SyncStatus.SYNCING -> "Synchronizuji..."
                            SyncStatus.SYNCED -> "Uloženo"
                        },
                        fontSize = 11.sp,
                        color = palette.textMuted
                    )
                }
            }
        }

        if (showNewChapterBox) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        OutlinedTextField(
                            value = newChapterTitle,
                            onValueChange = onNewChapterTitleChange,
                            placeholder = { Text("Název nové kapitoly...") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { onCreateChapter() }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("new_chapter_input")
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = onCancelNewChapter) {
                                Text("Zrušit", color = palette.textMuted)
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = onCreateChapter,
                                colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("save_chapter_btn")
                            ) {
                                Text("Vytvořit")
                            }
                        }
                    }
                }
            }
        }

        if (chapters.isEmpty()) {
            item {
                EmptyBox("Zatím nemáte žádné kapitoly. Klepněte na + vpravo dole.")
            }
        }

        items(chapters, key = { it.id }) { chap ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.surface,
                border = BorderStroke(1.dp, palette.sand),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { onChapterClick(chap.id) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.beige)
                        ) {
                            Icon(Icons.Default.Folder, contentDescription = null, tint = palette.accent, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = chap.title,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = formatPageCountCz(chap.pages.size),
                                fontSize = 12.sp,
                                color = palette.textMuted
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { onChapterMenuClick(chap.id) },
                            modifier = Modifier.testTag("chapter_menu_${chap.title}")
                        ) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Možnosti kapitoly", tint = palette.textMuted)
                        }
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = palette.textMuted.copy(alpha = 0.6f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun PagesScreen(
    chapter: Chapter?,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onPageClick: (String) -> Unit,
    onPageMenuClick: (String, String) -> Unit
) {
    val palette = LocalNotariumPalette.current
    if (chapter == null) {
        Box(Modifier.fillMaxSize().padding(16.dp)) {
            EmptyBox("Nebyla vybrána žádná kapitola.")
        }
        return
    }

    NotariumPullToRefresh(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh
    ) {
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "STRÁNKY V KAPITOLE",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp,
                    color = palette.textMuted
                )
                Text(
                    formatPageCountCz(chapter.pages.size),
                    fontSize = 12.sp,
                    color = palette.textMuted
                )
            }
        }

        if (chapter.pages.isEmpty()) {
            item {
                EmptyBox("Kapitola je prázdná. Klepněte na + pro novou stránku.")
            }
        }

        items(chapter.pages, key = { it.id }) { page ->
            val snippet = if (page.type == PageType.TODO) {
                val done = page.todos.count { it.done }
                if (page.todos.isNotEmpty()) "Úkoly: $done/${page.todos.size} splněno" else "Prázdný seznam úkolů"
            } else {
                page.content.trim().ifEmpty { "Prázdná textová poznámka" }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (page.pinned) palette.beige else palette.surface,
                border = BorderStroke(
                    width = if (page.pinned) 1.5.dp else 1.dp,
                    color = if (page.pinned) palette.accent.copy(alpha = 0.6f) else palette.sand
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { onPageClick(page.id) }
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (page.pinned) {
                                Icon(
                                    imageVector = Icons.Filled.PushPin,
                                    contentDescription = "Připnuto navrch",
                                    tint = palette.accent,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .testTag("pinned_badge_${page.title}")
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                text = page.title.ifBlank { "Bez názvu" },
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (page.type == PageType.TODO) {
                                Text(
                                    text = "To-Do",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.accent,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.accent.copy(alpha = 0.15f))
                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                            }
                            IconButton(
                                onClick = { onPageMenuClick(chapter.id, page.id) },
                                modifier = Modifier
                                    .size(32.dp)
                                    .testTag("page_menu_${page.title}")
                            ) {
                                Icon(Icons.Default.MoreVert, contentDescription = "Možnosti stránky", tint = palette.textMuted, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = snippet,
                        fontSize = 13.sp,
                        color = palette.textMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 18.sp
                    )
                }
            }
        }
    }
    }
}

@Composable
private fun EditorScreen(
    page: Page?,
    syncStatus: SyncStatus,
    onTitleChange: (String) -> Unit,
    onContentChange: (String) -> Unit,
    onTypeChange: (PageType) -> Unit,
    onAddTodo: (String) -> Unit,
    onToggleTodo: (String) -> Unit,
    onTodoTextChange: (String, String) -> Unit,
    onMoveTodo: (String, Int) -> Unit,
    onDeleteTodo: (String) -> Unit
) {
    val palette = LocalNotariumPalette.current
    if (page == null) {
        Box(Modifier.fillMaxSize().padding(16.dp)) {
            EmptyBox("Nebyla vybrána žádná stránka.")
        }
        return
    }

    var newTodoInput by remember(page.id) { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 120.dp)
    ) {
        // Přepínač Čistý text vs. Seznam úkolů
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.beige)
                    .border(1.dp, palette.sand, RoundedCornerShape(12.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ModeChip(
                    selected = page.type == PageType.TEXT,
                    icon = Icons.Default.Description,
                    label = "Čistý text",
                    tag = "mode_text_btn",
                    onClick = { onTypeChange(PageType.TEXT) }
                )
                ModeChip(
                    selected = page.type == PageType.TODO,
                    icon = Icons.Default.CheckCircleOutline,
                    label = "Seznam úkolů",
                    tag = "mode_todo_btn",
                    onClick = { onTypeChange(PageType.TODO) }
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(
                            when (syncStatus) {
                                SyncStatus.OFFLINE -> palette.warning
                                SyncStatus.SYNCING -> palette.accent
                                SyncStatus.SYNCED -> palette.success
                            }
                        )
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = when (syncStatus) {
                        SyncStatus.OFFLINE -> "Offline"
                        SyncStatus.SYNCING -> "Ukládám..."
                        SyncStatus.SYNCED -> "Uloženo"
                    },
                    fontSize = 11.sp,
                    color = palette.textMuted
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        // Zvýrazněný nadpis stránky
        BasicTextField(
            value = page.title,
            onValueChange = onTitleChange,
            textStyle = TextStyle(
                fontSize = 25.sp,
                fontWeight = FontWeight.Bold,
                color = palette.accent
            ),
            cursorBrush = SolidColor(palette.accent),
            singleLine = true,
            decorationBox = { inner ->
                Box(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                    if (page.title.isEmpty()) {
                        Text(
                            "Název stránky...",
                            fontSize = 25.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.accent.copy(alpha = 0.4f)
                        )
                    }
                    inner()
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("editor_title_input")
        )
        HorizontalDivider(color = palette.accent.copy(alpha = 0.3f), thickness = 1.dp)

        Spacer(Modifier.height(16.dp))

        if (page.type == PageType.TEXT) {
            BasicTextField(
                value = page.content,
                onValueChange = onContentChange,
                textStyle = TextStyle(
                    fontSize = 16.sp,
                    lineHeight = 25.sp,
                    color = palette.textPrimary
                ),
                cursorBrush = SolidColor(palette.accent),
                decorationBox = { inner ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 320.dp)
                    ) {
                        if (page.content.isEmpty()) {
                            Text(
                                "Začněte psát svou poznámku...",
                                fontSize = 16.sp,
                                color = palette.textMuted.copy(alpha = 0.55f)
                            )
                        }
                        inner()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_plain_text")
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                page.todos.forEachIndexed { index, todo ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(24.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (todo.done) palette.accent else palette.surface)
                                .border(
                                    1.5.dp,
                                    if (todo.done) palette.accent else palette.textMuted.copy(alpha = 0.5f),
                                    RoundedCornerShape(7.dp)
                                )
                                .clickable { onToggleTodo(todo.id) }
                                .testTag("todo_checkbox_${todo.text}")
                        ) {
                            if (todo.done) {
                                Icon(Icons.Default.Check, contentDescription = "Splněno", tint = Color.White, modifier = Modifier.size(15.dp))
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        BasicTextField(
                            value = todo.text,
                            onValueChange = { onTodoTextChange(todo.id, it) },
                            textStyle = TextStyle(
                                fontSize = 16.sp,
                                color = if (todo.done) palette.textMuted else palette.textPrimary,
                                textDecoration = if (todo.done) TextDecoration.LineThrough else TextDecoration.None
                            ),
                            cursorBrush = SolidColor(palette.accent),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { onMoveTodo(todo.id, -1) },
                            enabled = index > 0,
                            modifier = Modifier
                                .size(28.dp)
                                .testTag("todo_up_${todo.text}")
                        ) {
                            Icon(
                                Icons.Default.ArrowUpward,
                                contentDescription = "Posunout nahoru",
                                tint = if (index > 0) palette.textMuted else palette.textMuted.copy(alpha = 0.25f),
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        IconButton(
                            onClick = { onMoveTodo(todo.id, 1) },
                            enabled = index < page.todos.lastIndex,
                            modifier = Modifier
                                .size(28.dp)
                                .testTag("todo_down_${todo.text}")
                        ) {
                            Icon(
                                Icons.Default.ArrowDownward,
                                contentDescription = "Posunout dolů",
                                tint = if (index < page.todos.lastIndex) palette.textMuted else palette.textMuted.copy(alpha = 0.25f),
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        IconButton(
                            onClick = { onDeleteTodo(todo.id) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Odstranit", tint = palette.textMuted, modifier = Modifier.size(16.dp))
                        }
                    }
                }

                // Přidání nové položky (Enter / tlačítko +)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(24.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .border(1.5.dp, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(7.dp))
                            .clickable {
                                if (newTodoInput.isNotBlank()) {
                                    onAddTodo(newTodoInput)
                                    newTodoInput = ""
                                }
                            }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Přidat úkol", tint = palette.accent, modifier = Modifier.size(15.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    BasicTextField(
                        value = newTodoInput,
                        onValueChange = { newTodoInput = it },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 16.sp, color = palette.textPrimary),
                        cursorBrush = SolidColor(palette.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            if (newTodoInput.isNotBlank()) {
                                onAddTodo(newTodoInput)
                                newTodoInput = ""
                            }
                        }),
                        decorationBox = { inner ->
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Box(modifier = Modifier.padding(vertical = 6.dp)) {
                                    if (newTodoInput.isEmpty()) {
                                        Text(
                                            "Přidat položku (Enter)...",
                                            fontSize = 16.sp,
                                            color = palette.textMuted.copy(alpha = 0.6f)
                                        )
                                    }
                                    inner()
                                }
                                HorizontalDivider(color = palette.sand)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("new_todo_input")
                    )
                }
            }
        }
    }
}

@Composable
private fun ModeChip(
    selected: Boolean,
    icon: ImageVector,
    label: String,
    tag: String,
    onClick: () -> Unit
) {
    val palette = LocalNotariumPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) palette.cream else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag(tag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) palette.accent else palette.textMuted,
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) palette.accent else palette.textMuted,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun ArchiveScreen(
    archivedChapters: List<Chapter>,
    archivedPages: List<WrappedPage>,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onRestoreChapter: (String) -> Unit,
    onTrashChapter: (String) -> Unit,
    onRestorePage: (String) -> Unit,
    onTrashPage: (String) -> Unit
) {
    val palette = LocalNotariumPalette.current
    NotariumPullToRefresh(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh
    ) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item {
                Text(
                    "Archivované kapitoly a stránky. Můžete je kdykoliv obnovit zpět.",
                    fontSize = 12.sp,
                    color = palette.textMuted,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
            if (archivedChapters.isEmpty() && archivedPages.isEmpty()) {
                item { EmptyBox("Archiv je prázdný.") }
            }
            items(archivedChapters, key = { "ac_${it.id}" }) { chap ->
                ArchiveTrashCard(
                    badgeText = "KAPITOLA",
                    badgeAccent = true,
                    title = chap.title,
                    primaryLabel = "Obnovit",
                    secondaryLabel = "Do koše",
                    secondaryDanger = false,
                    onPrimary = { onRestoreChapter(chap.id) },
                    onSecondary = { onTrashChapter(chap.id) }
                )
            }
            items(archivedPages, key = { "ap_${it.id}" }) { entry ->
                ArchiveTrashCard(
                    badgeText = "STRÁNKA · ${entry.originalChapterTitle}",
                    badgeAccent = false,
                    title = entry.page.title.ifBlank { "Bez názvu" },
                    primaryLabel = "Obnovit",
                    secondaryLabel = "Do koše",
                    secondaryDanger = false,
                    onPrimary = { onRestorePage(entry.id) },
                    onSecondary = { onTrashPage(entry.id) }
                )
            }
        }
    }
}

@Composable
private fun TrashScreen(
    trashedChapters: List<Chapter>,
    trashedPages: List<WrappedPage>,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onRestoreChapter: (String) -> Unit,
    onDeleteChapter: (Chapter) -> Unit,
    onRestorePage: (String) -> Unit,
    onDeletePage: (WrappedPage) -> Unit,
    onEmptyTrash: () -> Unit
) {
    val palette = LocalNotariumPalette.current
    val hasItems = trashedChapters.isNotEmpty() || trashedPages.isNotEmpty()

    NotariumPullToRefresh(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh
    ) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Smazané položky", fontSize = 12.sp, color = palette.textMuted)
                    TextButton(
                        onClick = onEmptyTrash,
                        enabled = hasItems,
                        modifier = Modifier.testTag("empty_trash_btn")
                    ) {
                        Text(
                            "Vysypat koš",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (hasItems) palette.danger else palette.textMuted
                        )
                    }
                }
            }
            if (!hasItems) {
                item { EmptyBox("Koš je prázdný.") }
            }
            items(trashedChapters, key = { "tc_${it.id}" }) { chap ->
                ArchiveTrashCard(
                    badgeText = "KAPITOLA",
                    badgeAccent = true,
                    title = chap.title,
                    primaryLabel = "Vrátit poznámku",
                    secondaryLabel = "Smazat poznámku",
                    secondaryDanger = true,
                    onPrimary = { onRestoreChapter(chap.id) },
                    onSecondary = { onDeleteChapter(chap) }
                )
            }
            items(trashedPages, key = { "tp_${it.id}" }) { entry ->
                ArchiveTrashCard(
                    badgeText = "STRÁNKA",
                    badgeAccent = false,
                    title = entry.page.title.ifBlank { "Bez názvu" },
                    primaryLabel = "Vrátit poznámku",
                    secondaryLabel = "Smazat poznámku",
                    secondaryDanger = true,
                    onPrimary = { onRestorePage(entry.id) },
                    onSecondary = { onDeletePage(entry) }
                )
            }
        }
    }
}

@Composable
private fun ArchiveTrashCard(
    badgeText: String,
    badgeAccent: Boolean,
    title: String,
    primaryLabel: String,
    secondaryLabel: String,
    secondaryDanger: Boolean,
    onPrimary: () -> Unit,
    onSecondary: () -> Unit
) {
    val palette = LocalNotariumPalette.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.surface,
        border = BorderStroke(1.dp, palette.sand),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column {
                Text(
                    text = badgeText,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (badgeAccent) palette.accent else palette.textMuted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (badgeAccent) palette.accent.copy(alpha = 0.15f) else palette.beige)
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                )
                Spacer(Modifier.height(6.dp))
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onPrimary,
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(primaryLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = onSecondary,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (secondaryDanger) palette.danger.copy(alpha = 0.12f) else palette.beige,
                        contentColor = if (secondaryDanger) palette.danger else palette.textPrimary
                    ),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(secondaryLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(
    uiState: NotariumUiState,
    feedback: String?,
    onSelectTheme: (NotariumThemeMode) -> Unit,
    onUiScaleChange: (Float) -> Unit,
    onConnectVault: (String, String, String) -> Unit,
    onDisconnectVault: () -> Unit,
    onSyncNow: () -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit
) {
    val palette = LocalNotariumPalette.current
    var themeMenuExpanded by remember { mutableStateOf(false) }
    var sliderScale by remember(uiState.uiScale) { mutableFloatStateOf(uiState.uiScale) }
    val scalePercent = (sliderScale * 100f).roundToInt()
    var repoInput by remember(uiState.vaultRepo) { mutableStateOf(uiState.vaultRepo.ifBlank { VaultConfig.DEFAULT_REPO }) }
    var tokenInput by remember(uiState.vaultToken) { mutableStateOf(uiState.vaultToken) }
    var passphraseInput by remember(uiState.vaultPassphrase) { mutableStateOf(uiState.vaultPassphrase) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Barevné téma (ComboBox)
        SettingsSectionCard(
            title = "Barevné téma",
            subtitle = "Vyberte si pastelové nebo moderní barevné schéma"
        ) {
            val activeTheme = uiState.data.theme
            val activePalette = paletteFor(activeTheme)
            ExposedDropdownMenuBox(
                expanded = themeMenuExpanded,
                onExpandedChange = { themeMenuExpanded = !themeMenuExpanded },
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = activeTheme.label,
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    leadingIcon = {
                        Row(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .border(1.dp, Color.Black.copy(alpha = 0.14f), CircleShape)
                        ) {
                            Box(Modifier.weight(1f).fillMaxHeight().background(activePalette.cream))
                            Box(Modifier.weight(1f).fillMaxHeight().background(activePalette.accent))
                        }
                    },
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = themeMenuExpanded)
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = palette.surface,
                        unfocusedContainerColor = palette.surface,
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.sand,
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary
                    ),
                    modifier = Modifier
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth()
                        .testTag("theme_dropdown")
                )

                ExposedDropdownMenu(
                    expanded = themeMenuExpanded,
                    onDismissRequest = { themeMenuExpanded = false },
                    containerColor = palette.surface
                ) {
                    NotariumThemeMode.entries.forEach { mode ->
                        val p = paletteFor(mode)
                        val selected = activeTheme == mode
                        DropdownMenuItem(
                            text = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .border(1.dp, Color.Black.copy(alpha = 0.14f), CircleShape)
                                    ) {
                                        Box(Modifier.weight(1f).fillMaxHeight().background(p.cream))
                                        Box(Modifier.weight(1f).fillMaxHeight().background(p.accent))
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = mode.label,
                                        fontSize = 14.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) palette.accent else palette.textPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (selected) {
                                        Icon(
                                            Icons.Default.Check,
                                            contentDescription = "Vybráno",
                                            tint = palette.accent,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            },
                            onClick = {
                                themeMenuExpanded = false
                                onSelectTheme(mode)
                            },
                            modifier = Modifier.testTag("theme_${mode.wireValue}")
                        )
                    }
                }
            }
        }

        // 2. Zvětšení (texty UI, poznámky i grafické prvky)
        SettingsSectionCard(
            title = "Zvětšení",
            subtitle = "Měřítko všech textů, poznámek i grafických prvků rozhraní"
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Aktuální velikost",
                        fontSize = 12.sp,
                        color = palette.textMuted
                    )
                    Text(
                        text = "$scalePercent %",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.accent.copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                            .testTag("zoom_percent_label")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = palette.surface,
                        border = BorderStroke(1.dp, palette.sand),
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = uiState.uiScale > 0.85f) {
                                val next = (uiState.uiScale - 0.05f).coerceIn(0.85f, 1.40f)
                                sliderScale = next
                                onUiScaleChange(next)
                            }
                            .testTag("zoom_minus_btn")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.Remove,
                                contentDescription = "Zmenšit",
                                tint = palette.textPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    Slider(
                        value = sliderScale,
                        onValueChange = { raw ->
                            sliderScale = (Math.round(raw * 20f) / 20f).coerceIn(0.85f, 1.40f)
                        },
                        onValueChangeFinished = {
                            onUiScaleChange(sliderScale)
                        },
                        valueRange = 0.85f..1.40f,
                        steps = 10,
                        colors = SliderDefaults.colors(
                            thumbColor = palette.accent,
                            activeTrackColor = palette.accent,
                            inactiveTrackColor = palette.sand,
                            activeTickColor = Color.White.copy(alpha = 0.7f),
                            inactiveTickColor = palette.textMuted.copy(alpha = 0.4f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("zoom_slider")
                    )

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = palette.surface,
                        border = BorderStroke(1.dp, palette.sand),
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = uiState.uiScale < 1.40f) {
                                val next = (uiState.uiScale + 0.05f).coerceIn(0.85f, 1.40f)
                                sliderScale = next
                                onUiScaleChange(next)
                            }
                            .testTag("zoom_plus_btn")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.Add,
                                contentDescription = "Zvětšit",
                                tint = palette.textPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("85 %", fontSize = 11.sp, color = palette.textMuted)
                    Text(
                        text = "100 % (výchozí)",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (scalePercent == 100) palette.textMuted else palette.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                sliderScale = 1.0f
                                onUiScaleChange(1.0f)
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("zoom_reset_btn")
                    )
                    Text("140 %", fontSize = 11.sp, color = palette.textMuted)
                }
            }
        }

        // 3. Šifrovaná synchronizace (GitHub trezor E2EE)
        SettingsSectionCard(
            title = "Šifrovaný GitHub trezor (E2EE)",
            subtitle = "AES-256-GCM + PBKDF2-SHA256 · trvalé přihlášení bez OAuth"
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.surface)
                        .border(1.dp, palette.sand, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (uiState.vaultConnected) {
                            "Připojeno trvale: ${uiState.vaultRepo}/${VaultConfig.VAULT_FILE_PATH}"
                        } else {
                            "Nepřipojeno – zadejte privátní repozitář, GitHub token a šifrovací heslo."
                        },
                        fontSize = 12.sp,
                        color = palette.textPrimary
                    )
                    OutlinedTextField(
                        value = repoInput,
                        onValueChange = { repoInput = it },
                        singleLine = true,
                        label = { Text("GitHub repozitář") },
                        placeholder = { Text(VaultConfig.DEFAULT_REPO) },
                        modifier = Modifier.fillMaxWidth().testTag("vault_repo_input")
                    )
                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        label = { Text("GitHub Personal Access Token") },
                        placeholder = { Text("github_pat_...") },
                        modifier = Modifier.fillMaxWidth().testTag("vault_token_input")
                    )
                    OutlinedTextField(
                        value = passphraseInput,
                        onValueChange = { passphraseInput = it },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        label = { Text("Šifrovací heslo (E2EE)") },
                        modifier = Modifier.fillMaxWidth().testTag("vault_passphrase_input")
                    )
                    Button(
                        onClick = { onConnectVault(repoInput, tokenInput, passphraseInput) },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().testTag("vault_save_connect_btn")
                    ) {
                        Text("Uložit a synchronizovat", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    if (uiState.vaultConnected) {
                        OutlinedButton(
                            onClick = onDisconnectVault,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, palette.sand),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.danger),
                            modifier = Modifier.fillMaxWidth().testTag("vault_disconnect_btn")
                        ) {
                            Text("Odpojit trezor", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                Button(
                    onClick = onSyncNow,
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().testTag("sync_now_btn")
                ) {
                    Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Synchronizovat nyní", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }

                uiState.syncMessage?.let {
                    Text(it, fontSize = 11.sp, color = palette.textMuted, modifier = Modifier.testTag("sync_message_text"))
                }
            }
        }

        // 4. Export dat
        SettingsSectionCard(
            title = "Export dat",
            subtitle = "Stáhněte zálohu všech poznámek ve formátu JSON."
        ) {
            Button(
                onClick = onExportJson,
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Stáhnout zálohu (.json)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // 5. Import dat
        SettingsSectionCard(
            title = "Import dat",
            subtitle = "Obnovte poznámky ze záložního souboru .json."
        ) {
            OutlinedButton(
                onClick = onImportJson,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, palette.sand),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = palette.surface, contentColor = palette.textPrimary),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Vybrat soubor (.json)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            feedback?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, fontSize = 11.sp, color = palette.success)
            }
        }

        // 6. Informace o verzi aplikace
        SettingsSectionCard(
            title = "O aplikaci",
            subtitle = "Offline-first poznámky se šifrovanou synchronizací (AES-256-GCM)"
        ) {
            Text(
                text = "Notarium Android v${AppVersionInfo.NAME} (build ${AppVersionInfo.CODE})",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
                modifier = Modifier.testTag("settings_version_text")
            )
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    val palette = LocalNotariumPalette.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.beige,
        border = BorderStroke(1.dp, palette.sand),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, fontSize = 12.sp, color = palette.textMuted)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun BottomSheetContent(
    title: String,
    subtitle: String,
    onClose: () -> Unit,
    content: @Composable () -> Unit
) {
    val palette = LocalNotariumPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp)
    ) {
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, fontSize = 12.sp, color = palette.textMuted)
        Spacer(Modifier.height(12.dp))
        content()
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onClose,
            colors = ButtonDefaults.buttonColors(containerColor = palette.beige, contentColor = palette.textPrimary),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Zavřít")
        }
    }
}

@Composable
private fun SheetActionItem(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    accent: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val palette = LocalNotariumPalette.current
    val tint = when {
        !enabled -> palette.textMuted.copy(alpha = 0.35f)
        danger -> palette.danger
        accent -> palette.accent
        else -> palette.textPrimary
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = tint)
    }
}

@Composable
private fun EmptyBox(message: String) {
    val palette = LocalNotariumPalette.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.beige.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, palette.sand),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = message,
            fontSize = 13.sp,
            color = palette.textMuted,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 32.dp)
        )
    }
}

private fun formatPageCountCz(count: Int): String = when {
    count == 1 -> "1 stránka"
    count in 2..4 -> "$count stránky"
    else -> "$count stránek"
}
