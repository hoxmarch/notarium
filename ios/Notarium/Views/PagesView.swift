import SwiftUI

struct PagesView: View {
    @EnvironmentObject private var store: NotariumStore
    let chapterId: String
    @Binding var navPath: [NotesRoute]

    @State private var copyTargetPage: Page? = nil

    private var chapter: Chapter? {
        store.data.chapters.first { $0.id == chapterId }
    }

    var body: some View {
        let p = store.palette
        let scale = store.uiScale

        ZStack(alignment: .bottomTrailing) {
            p.cream.ignoresSafeArea()

            if let chapter {
                let hasPinnedFirst = chapter.pages.first?.pinned == true

                ScrollView {
                    LazyVStack(spacing: 10) {
                        HStack {
                            Text("STRÁNKY V KAPITOLE")
                                .font(.system(size: 11 * scale, weight: .semibold))
                                .tracking(0.8)
                                .foregroundStyle(p.textMuted)
                            Spacer()
                            Text(formatPageCountCz(chapter.pages.count))
                                .font(.system(size: 12 * scale))
                                .foregroundStyle(p.textMuted)
                        }
                        .padding(.horizontal, 4)

                        if chapter.pages.isEmpty {
                            EmptyStateCard(message: "Kapitola je prázdná. Klepněte na + pro novou stránku.", palette: p, scale: scale)
                        } else {
                            ForEach(Array(chapter.pages.enumerated()), id: \.element.id) { idx, page in
                                PageRowCard(
                                    page: page,
                                    index: idx,
                                    total: chapter.pages.count,
                                    hasPinnedFirst: hasPinnedFirst,
                                    palette: p,
                                    scale: scale,
                                    onTap: {
                                        navPath.append(.editor(chapterId: chapter.id, pageId: page.id))
                                    },
                                    onTogglePin: {
                                        store.togglePinPage(chapterId: chapter.id, pageId: page.id)
                                    },
                                    onMoveUp: {
                                        store.movePage(chapterId: chapter.id, pageId: page.id, delta: -1)
                                    },
                                    onMoveDown: {
                                        store.movePage(chapterId: chapter.id, pageId: page.id, delta: 1)
                                    },
                                    onCopy: {
                                        copyTargetPage = page
                                    },
                                    onArchive: {
                                        store.archivePage(chapterId: chapter.id, pageId: page.id)
                                    },
                                    onTrash: {
                                        store.trashPage(chapterId: chapter.id, pageId: page.id)
                                    }
                                )
                            }
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 14)
                    .padding(.bottom, 96)
                }

                Button {
                    if let created = store.createPage(in: chapter.id) {
                        navPath.append(.editor(chapterId: chapter.id, pageId: created.id))
                    }
                } label: {
                    Image(systemName: "plus")
                        .font(.system(size: 22, weight: .bold))
                        .foregroundStyle(.white)
                        .frame(width: 56, height: 56)
                        .background(p.accent, in: RoundedRectangle(cornerRadius: 16))
                        .shadow(color: .black.opacity(0.16), radius: 6, y: 3)
                }
                .accessibilityIdentifier("fab_add_page")
                .padding(.trailing, 20)
                .padding(.bottom, 20)
            } else {
                EmptyStateCard(message: "Kapitola nebyla nalezena.", palette: p, scale: scale)
                    .padding(16)
            }
        }
        .navigationTitle(chapter?.title ?? "Stránky")
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(p.beige, for: .navigationBar)
        .toolbarBackground(.visible, for: .navigationBar)
        .sheet(item: $copyTargetPage) { page in
            CopyPageSheet(sourceChapterId: chapterId, page: page)
        }
    }
}

private struct PageRowCard: View {
    let page: Page
    let index: Int
    let total: Int
    let hasPinnedFirst: Bool
    let palette: NotariumPalette
    let scale: Double
    let onTap: () -> Void
    let onTogglePin: () -> Void
    let onMoveUp: () -> Void
    let onMoveDown: () -> Void
    let onCopy: () -> Void
    let onArchive: () -> Void
    let onTrash: () -> Void

    private var snippet: String {
        if page.type == .todo {
            let done = page.todos.filter { $0.done }.count
            return page.todos.isEmpty ? "Prázdný seznam úkolů" : "Úkoly: \(done)/\(page.todos.count) splněno"
        }
        let trimmed = page.content.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? "Prázdná textová poznámka" : trimmed
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 6) {
                Button(action: onTap) {
                    HStack(spacing: 6) {
                        if page.pinned {
                            Image(systemName: "pin.fill")
                                .font(.system(size: 13))
                                .foregroundStyle(palette.accent)
                                .accessibilityIdentifier("pinned_badge_\(page.title)")
                        }
                        Text(page.title.isEmpty ? "Bez názvu" : page.title)
                            .font(.system(size: 16 * scale, weight: .semibold))
                            .foregroundStyle(palette.accent)
                            .lineLimit(1)
                        Spacer()
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                if page.type == .todo {
                    Text("To-Do")
                        .font(.system(size: 10 * scale, weight: .semibold))
                        .foregroundStyle(palette.accent)
                        .padding(.horizontal, 7)
                        .padding(.vertical, 2)
                        .background(palette.accent.opacity(0.15), in: RoundedRectangle(cornerRadius: 6))
                }

                Menu {
                    Button(
                        page.pinned ? "Odepnout z první pozice" : "Připnout navrch (Pin up)",
                        systemImage: page.pinned ? "pin.slash" : "pin.fill",
                        action: onTogglePin
                    )
                    if !page.pinned && index > (hasPinnedFirst ? 1 : 0) {
                        Button("Posunout výše", systemImage: "arrow.up", action: onMoveUp)
                    }
                    if !page.pinned && index < total - 1 {
                        Button("Posunout níže", systemImage: "arrow.down", action: onMoveDown)
                    }
                    Button("Zkopírovat do vybrané kapitoly", systemImage: "doc.on.doc", action: onCopy)
                    Divider()
                    Button("Přesunout do archivu", systemImage: "archivebox", action: onArchive)
                    Button("Přesunout do koše", systemImage: "trash", role: .destructive, action: onTrash)
                } label: {
                    Image(systemName: "ellipsis")
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(palette.textMuted)
                        .frame(width: 30, height: 30)
                }
            }

            Button(action: onTap) {
                Text(snippet)
                    .font(.system(size: 13 * scale))
                    .foregroundStyle(palette.textMuted)
                    .lineLimit(2)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            .buttonStyle(.plain)
        }
        .padding(14)
        .background(page.pinned ? palette.beige : palette.surface, in: RoundedRectangle(cornerRadius: 16))
        .overlay(
            RoundedRectangle(cornerRadius: 16)
                .stroke(page.pinned ? palette.accent.opacity(0.6) : palette.sand, lineWidth: page.pinned ? 1.5 : 1)
        )
    }
}

struct CopyPageSheet: View {
    @EnvironmentObject private var store: NotariumStore
    @Environment(\.dismiss) private var dismiss
    let sourceChapterId: String
    let page: Page

    var body: some View {
        let p = store.palette
        NavigationStack {
            List {
                Section("Vyberte cílovou kapitolu pro „\(page.title.isEmpty ? "Bez názvu" : page.title)“") {
                    ForEach(store.data.chapters) { chap in
                        Button {
                            store.copyPage(sourceChapterId: sourceChapterId, pageId: page.id, targetChapterId: chap.id)
                            dismiss()
                        } label: {
                            HStack {
                                Image(systemName: "folder.fill")
                                    .foregroundStyle(p.accent)
                                Text(chap.title)
                                    .foregroundStyle(p.textPrimary)
                                Spacer()
                                if chap.id == sourceChapterId {
                                    Text("aktuální")
                                        .font(.caption)
                                        .foregroundStyle(p.textMuted)
                                }
                            }
                        }
                    }
                }
            }
            .navigationTitle("Zkopírovat stránku")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Zrušit") { dismiss() }
                }
            }
        }
    }
}
