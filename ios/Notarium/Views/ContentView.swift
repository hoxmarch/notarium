import SwiftUI

enum NotariumTab: Hashable {
    case chapters, archive, trash, settings
}

enum NotesRoute: Hashable {
    case chapter(String)
    case editor(chapterId: String, pageId: String)
}

struct ContentView: View {
    @EnvironmentObject private var store: NotariumStore
    @State private var selectedTab: NotariumTab = .chapters
    @State private var navPath: [NotesRoute] = []

    var body: some View {
        let p = store.palette

        ZStack(alignment: .bottom) {
            TabView(selection: $selectedTab) {
                NavigationStack(path: $navPath) {
                    ChaptersRootView(navPath: $navPath)
                        .navigationDestination(for: NotesRoute.self) { route in
                            switch route {
                            case .chapter(let chapId):
                                PagesView(chapterId: chapId, navPath: $navPath)
                            case .editor(let chapId, let pageId):
                                EditorView(chapterId: chapId, pageId: pageId, navPath: $navPath)
                            }
                        }
                }
                .tabItem {
                    Label("Kapitoly", systemImage: "folder.fill")
                }
                .tag(NotariumTab.chapters)

                NavigationStack {
                    ArchiveView()
                }
                .tabItem {
                    Label("Archiv", systemImage: "archivebox.fill")
                }
                .badge(store.archiveCount)
                .tag(NotariumTab.archive)

                NavigationStack {
                    TrashView()
                }
                .tabItem {
                    Label("Koš", systemImage: "trash.fill")
                }
                .badge(store.trashCount)
                .tag(NotariumTab.trash)

                NavigationStack {
                    SettingsView()
                }
                .tabItem {
                    Label("Nastavení", systemImage: "gearshape.fill")
                }
                .tag(NotariumTab.settings)
            }
            .tint(p.accent)

            if let toast = store.toastMessage {
                Text(toast)
                    .font(.system(size: 13 * store.uiScale, weight: .medium))
                    .foregroundStyle(.white)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                    .background(p.textPrimary.opacity(0.92), in: Capsule())
                    .padding(.bottom, 64)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        .animation(.easeInOut(duration: 0.2), value: store.toastMessage)
    }
}

private struct ChaptersRootView: View {
    @EnvironmentObject private var store: NotariumStore
    @Binding var navPath: [NotesRoute]

    @State private var showNewChapterSheet = false
    @State private var newChapterTitle = ""
    @State private var renameTarget: Chapter? = nil
    @State private var renameTitle = ""
    @State private var showUnlockConfirm = false

    @State private var gateRepo = VaultConfig.defaultRepo
    @State private var gateToken = ""
    @State private var gatePassphrase = ""

    var body: some View {
        let p = store.palette
        let scale = store.uiScale

        ZStack(alignment: .bottomTrailing) {
            p.cream.ignoresSafeArea()

            if store.isEditingLocked {
                ScrollView {
                    VStack(spacing: 14) {
                        ZStack {
                            RoundedRectangle(cornerRadius: 14)
                                .fill(p.beige)
                                .frame(width: 52, height: 52)
                            Image(systemName: "lock.shield.fill")
                                .font(.system(size: 24))
                                .foregroundStyle(p.accent)
                        }

                        Text("Nové zařízení – připojte šifrovaný trezor")
                            .font(.system(size: 19 * scale, weight: .bold))
                            .foregroundStyle(p.textPrimary)
                            .multilineTextAlignment(.center)

                        Text("Lokální databáze je prázdná. Aby nedošlo k přepsání vaší zálohy na GitHubu, je editace uzamčena do stažení a rozšifrování trezoru (AES-256-GCM).")
                            .font(.system(size: 13 * scale))
                            .foregroundStyle(p.textMuted)
                            .multilineTextAlignment(.center)

                        VStack(alignment: .leading, spacing: 10) {
                            TextField("GitHub repozitář", text: $gateRepo)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .padding(10)
                                .background(p.cream, in: RoundedRectangle(cornerRadius: 10))
                                .overlay(RoundedRectangle(cornerRadius: 10).stroke(p.sand, lineWidth: 1))

                            SecureField("GitHub Personal Access Token", text: $gateToken)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .padding(10)
                                .background(p.cream, in: RoundedRectangle(cornerRadius: 10))
                                .overlay(RoundedRectangle(cornerRadius: 10).stroke(p.sand, lineWidth: 1))

                            SecureField("Šifrovací heslo (E2EE)", text: $gatePassphrase)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .padding(10)
                                .background(p.cream, in: RoundedRectangle(cornerRadius: 10))
                                .overlay(RoundedRectangle(cornerRadius: 10).stroke(p.sand, lineWidth: 1))
                        }

                        Button {
                            store.connectVault(repoRaw: gateRepo, tokenRaw: gateToken, passphraseRaw: gatePassphrase, rollbackOnFailure: true)
                        } label: {
                            Text("Připojit trezor a stáhnout zálohu")
                                .font(.system(size: 14 * scale, weight: .semibold))
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 12)
                                .foregroundStyle(.white)
                                .background(p.accent, in: RoundedRectangle(cornerRadius: 12))
                        }
                        .accessibilityIdentifier("gate_connect_vault_btn")

                        Button {
                            showUnlockConfirm = true
                        } label: {
                            Text("Nemám zálohu – začít s prázdnou databází")
                                .font(.system(size: 13 * scale, weight: .medium))
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 10)
                                .foregroundStyle(p.textPrimary)
                                .background(p.surface, in: RoundedRectangle(cornerRadius: 12))
                                .overlay(RoundedRectangle(cornerRadius: 12).stroke(p.sand, lineWidth: 1))
                        }
                        .accessibilityIdentifier("gate_start_local_btn")

                        if let msg = store.syncMessage {
                            Text(msg)
                                .font(.system(size: 12 * scale))
                                .foregroundStyle(p.textMuted)
                                .multilineTextAlignment(.center)
                        }
                    }
                    .padding(20)
                    .background(p.surface, in: RoundedRectangle(cornerRadius: 20))
                    .overlay(RoundedRectangle(cornerRadius: 20).stroke(p.sand, lineWidth: 1))
                    .padding(20)
                }
                .onAppear { gateRepo = store.vaultRepo }
            } else {
                ScrollView {
                    LazyVStack(spacing: 10) {
                        HStack {
                            Text("KAPITOLY")
                                .font(.system(size: 11 * scale, weight: .semibold))
                                .tracking(0.8)
                                .foregroundStyle(p.textMuted)
                            Spacer()
                            SyncDotView(status: store.syncStatus, palette: p, scale: scale)
                        }
                        .padding(.horizontal, 4)

                        if store.data.chapters.isEmpty {
                            EmptyStateCard(message: "Zatím nemáte žádné kapitoly. Klepněte na + pro vytvoření první.", palette: p, scale: scale)
                        } else {
                            ForEach(Array(store.data.chapters.enumerated()), id: \.element.id) { idx, chap in
                                ChapterRowCard(
                                    chapter: chap,
                                    index: idx,
                                    total: store.data.chapters.count,
                                    palette: p,
                                    scale: scale,
                                    onTap: { navPath.append(.chapter(chap.id)) },
                                    onRename: {
                                        renameTarget = chap
                                        renameTitle = chap.title
                                    },
                                    onMoveUp: { store.moveChapter(id: chap.id, delta: -1) },
                                    onMoveDown: { store.moveChapter(id: chap.id, delta: 1) },
                                    onArchive: { store.archiveChapter(id: chap.id) },
                                    onTrash: { store.trashChapter(id: chap.id) }
                                )
                            }
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 14)
                    .padding(.bottom, 96)
                }

                // Plovoucí tlačítko +
                Button {
                    newChapterTitle = ""
                    showNewChapterSheet = true
                } label: {
                    Image(systemName: "plus")
                        .font(.system(size: 22, weight: .bold))
                        .foregroundStyle(.white)
                        .frame(width: 56, height: 56)
                        .background(p.accent, in: RoundedRectangle(cornerRadius: 16))
                        .shadow(color: .black.opacity(0.16), radius: 6, y: 3)
                }
                .accessibilityIdentifier("fab_add_chapter")
                .padding(.trailing, 20)
                .padding(.bottom, 20)
            }
        }
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .principal) {
                HStack(spacing: 8) {
                    Image("NotariumLogo")
                        .resizable()
                        .scaledToFill()
                        .frame(width: 28, height: 28)
                        .clipShape(RoundedRectangle(cornerRadius: 7))
                        .overlay(RoundedRectangle(cornerRadius: 7).stroke(p.sand, lineWidth: 1))
                    Text("Notarium")
                        .font(.system(size: 18 * scale, weight: .bold))
                        .foregroundStyle(p.textPrimary)
                }
            }
        }
        .toolbarBackground(p.beige, for: .navigationBar)
        .toolbarBackground(.visible, for: .navigationBar)
        .alert("Nová kapitola", isPresented: $showNewChapterSheet) {
            TextField("Název kapitoly...", text: $newChapterTitle)
            Button("Zrušit", role: .cancel) {}
            Button("Vytvořit") {
                if let created = store.createChapter(title: newChapterTitle) {
                    navPath.append(.chapter(created.id))
                }
            }
        }
        .alert("Přejmenovat kapitolu", isPresented: Binding(
            get: { renameTarget != nil },
            set: { if !$0 { renameTarget = nil } }
        )) {
            TextField("Název kapitoly", text: $renameTitle)
            Button("Zrušit", role: .cancel) { renameTarget = nil }
            Button("Uložit") {
                if let target = renameTarget {
                    store.renameChapter(id: target.id, newTitle: renameTitle)
                }
                renameTarget = nil
            }
        }
        .alert("Začít s novou prázdnou databází?", isPresented: $showUnlockConfirm) {
            Button("Zrušit", role: .cancel) {}
            Button("Potvrdit", role: .destructive) { store.unlockWithoutCloud() }
        } message: {
            Text("Editace bude odemčena bez stažení zálohy. Pokud později připojíte šifrovaný GitHub trezor dříve, než vytvoříte poznámky, cloudová záloha bude i tak upřednostněna.")
        }
    }
}

private struct ChapterRowCard: View {
    let chapter: Chapter
    let index: Int
    let total: Int
    let palette: NotariumPalette
    let scale: Double
    let onTap: () -> Void
    let onRename: () -> Void
    let onMoveUp: () -> Void
    let onMoveDown: () -> Void
    let onArchive: () -> Void
    let onTrash: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            Button(action: onTap) {
                HStack(spacing: 12) {
                    ZStack {
                        RoundedRectangle(cornerRadius: 11)
                            .fill(palette.beige)
                            .frame(width: 40, height: 40)
                        Image(systemName: "folder.fill")
                            .font(.system(size: 18))
                            .foregroundStyle(palette.accent)
                    }
                    VStack(alignment: .leading, spacing: 2) {
                        Text(chapter.title)
                            .font(.system(size: 16 * scale, weight: .semibold))
                            .foregroundStyle(palette.textPrimary)
                            .lineLimit(1)
                        Text(formatPageCountCz(chapter.pages.count))
                            .font(.system(size: 12 * scale))
                            .foregroundStyle(palette.textMuted)
                    }
                    Spacer()
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            Menu {
                Button("Přejmenovat", systemImage: "pencil", action: onRename)
                if index > 0 {
                    Button("Posunout výše", systemImage: "arrow.up", action: onMoveUp)
                }
                if index < total - 1 {
                    Button("Posunout níže", systemImage: "arrow.down", action: onMoveDown)
                }
                Divider()
                Button("Přesunout do archivu", systemImage: "archivebox", action: onArchive)
                Button("Přesunout do koše", systemImage: "trash", role: .destructive, action: onTrash)
            } label: {
                Image(systemName: "ellipsis")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(palette.textMuted)
                    .frame(width: 32, height: 32)
            }

            Image(systemName: "chevron.right")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(palette.textMuted.opacity(0.6))
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .background(palette.surface, in: RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(palette.sand, lineWidth: 1))
    }
}

struct SyncDotView: View {
    let status: SyncStatus
    let palette: NotariumPalette
    let scale: Double

    var body: some View {
        HStack(spacing: 5) {
            Circle()
                .fill(dotColor)
                .frame(width: 7, height: 7)
            Text(shortLabel)
                .font(.system(size: 11 * scale, weight: .medium))
                .foregroundStyle(palette.textMuted)
        }
    }

    private var dotColor: Color {
        switch status {
        case .offline: return palette.warning
        case .syncing: return palette.accent
        case .synced: return palette.success
        }
    }

    private var shortLabel: String {
        switch status {
        case .offline: return "Offline"
        case .syncing: return "Ukládám..."
        case .synced: return "Uloženo"
        }
    }
}

struct EmptyStateCard: View {
    let message: String
    let palette: NotariumPalette
    let scale: Double

    var body: some View {
        Text(message)
            .font(.system(size: 13 * scale))
            .foregroundStyle(palette.textMuted)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 16)
            .padding(.vertical, 28)
            .background(palette.beige.opacity(0.55), in: RoundedRectangle(cornerRadius: 16))
            .overlay(RoundedRectangle(cornerRadius: 16).stroke(palette.sand, lineWidth: 1))
    }
}
