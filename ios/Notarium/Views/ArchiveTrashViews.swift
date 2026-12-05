import SwiftUI

struct ArchiveView: View {
    @EnvironmentObject private var store: NotariumStore

    var body: some View {
        let p = store.palette
        let scale = store.uiScale

        ZStack {
            p.cream.ignoresSafeArea()

            ScrollView {
                LazyVStack(spacing: 10) {
                    if store.data.archivedChapters.isEmpty && store.data.archivedPages.isEmpty {
                        EmptyStateCard(message: "Archiv je prázdný.", palette: p, scale: scale)
                    } else {
                        ForEach(store.data.archivedChapters) { chap in
                            ManageItemCard(
                                badge: "Kapitola · \(formatPageCountCz(chap.pages.count))",
                                badgeAccent: true,
                                title: chap.title,
                                primaryTitle: "Obnovit",
                                secondaryTitle: "Do koše",
                                secondaryDanger: false,
                                palette: p,
                                scale: scale,
                                onPrimary: { store.restoreArchivedChapter(id: chap.id) },
                                onSecondary: { store.moveArchivedChapterToTrash(id: chap.id) }
                            )
                        }
                        ForEach(store.data.archivedPages) { entry in
                            ManageItemCard(
                                badge: "Stránka · z: \(entry.originalChapterTitle)",
                                badgeAccent: false,
                                title: entry.page.title.isEmpty ? "Bez názvu" : entry.page.title,
                                primaryTitle: "Obnovit",
                                secondaryTitle: "Do koše",
                                secondaryDanger: false,
                                palette: p,
                                scale: scale,
                                onPrimary: { store.restoreArchivedPage(wrapperId: entry.id) },
                                onSecondary: { store.moveArchivedPageToTrash(wrapperId: entry.id) }
                            )
                        }
                    }
                }
                .padding(16)
            }
        }
        .navigationTitle("Archiv")
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(p.beige, for: .navigationBar)
        .toolbarBackground(.visible, for: .navigationBar)
    }
}

struct TrashView: View {
    @EnvironmentObject private var store: NotariumStore
    @State private var showEmptyTrashConfirm = false

    var body: some View {
        let p = store.palette
        let scale = store.uiScale

        ZStack {
            p.cream.ignoresSafeArea()

            ScrollView {
                LazyVStack(spacing: 10) {
                    if store.data.trashedChapters.isEmpty && store.data.trashedPages.isEmpty {
                        EmptyStateCard(message: "Koš je prázdný.", palette: p, scale: scale)
                    } else {
                        Button(role: .destructive) {
                            showEmptyTrashConfirm = true
                        } label: {
                            HStack {
                                Image(systemName: "trash.fill")
                                Text("Vysypat koš")
                                    .font(.system(size: 13 * scale, weight: .semibold))
                            }
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 10)
                            .foregroundStyle(p.danger)
                            .background(p.danger.opacity(0.12), in: RoundedRectangle(cornerRadius: 12))
                        }

                        ForEach(store.data.trashedChapters) { chap in
                            ManageItemCard(
                                badge: "Kapitola · \(formatPageCountCz(chap.pages.count))",
                                badgeAccent: true,
                                title: chap.title,
                                primaryTitle: "Vrátit",
                                secondaryTitle: "Smazat",
                                secondaryDanger: true,
                                palette: p,
                                scale: scale,
                                onPrimary: { store.restoreTrashedChapter(id: chap.id) },
                                onSecondary: { store.deleteTrashedChapterPermanently(id: chap.id) }
                            )
                        }
                        ForEach(store.data.trashedPages) { entry in
                            ManageItemCard(
                                badge: "Stránka · z: \(entry.originalChapterTitle)",
                                badgeAccent: false,
                                title: entry.page.title.isEmpty ? "Bez názvu" : entry.page.title,
                                primaryTitle: "Vrátit poznámku",
                                secondaryTitle: "Smazat poznámku",
                                secondaryDanger: true,
                                palette: p,
                                scale: scale,
                                onPrimary: { store.restoreTrashedPage(wrapperId: entry.id) },
                                onSecondary: { store.deleteTrashedPagePermanently(wrapperId: entry.id) }
                            )
                        }
                    }
                }
                .padding(16)
            }
        }
        .navigationTitle("Koš")
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(p.beige, for: .navigationBar)
        .toolbarBackground(.visible, for: .navigationBar)
        .alert("Vysypat celý koš?", isPresented: $showEmptyTrashConfirm) {
            Button("Zrušit", role: .cancel) {}
            Button("Vysypat koš", role: .destructive) { store.emptyTrash() }
        } message: {
            Text("Všechny položky v koši budou trvale smazány. Tuto akci nelze vrátit zpět.")
        }
    }
}

private struct ManageItemCard: View {
    let badge: String
    let badgeAccent: Bool
    let title: String
    let primaryTitle: String
    let secondaryTitle: String
    let secondaryDanger: Bool
    let palette: NotariumPalette
    let scale: Double
    let onPrimary: () -> Void
    let onSecondary: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(badge)
                .font(.system(size: 10 * scale, weight: .semibold))
                .foregroundStyle(badgeAccent ? palette.accent : palette.textMuted)
                .padding(.horizontal, 7)
                .padding(.vertical, 3)
                .background(badgeAccent ? palette.accent.opacity(0.15) : palette.beige, in: RoundedRectangle(cornerRadius: 6))

            Text(title)
                .font(.system(size: 16 * scale, weight: .semibold))
                .foregroundStyle(palette.textPrimary)

            HStack(spacing: 8) {
                Button(action: onPrimary) {
                    Text(primaryTitle)
                        .font(.system(size: 12 * scale, weight: .semibold))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 9)
                        .foregroundStyle(.white)
                        .background(palette.accent, in: RoundedRectangle(cornerRadius: 10))
                }
                Button(action: onSecondary) {
                    Text(secondaryTitle)
                        .font(.system(size: 12 * scale, weight: .semibold))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 9)
                        .foregroundStyle(secondaryDanger ? palette.danger : palette.textPrimary)
                        .background(secondaryDanger ? palette.danger.opacity(0.12) : palette.beige, in: RoundedRectangle(cornerRadius: 10))
                }
            }
        }
        .padding(14)
        .background(palette.surface, in: RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(palette.sand, lineWidth: 1))
    }
}
