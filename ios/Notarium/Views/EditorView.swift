import SwiftUI

struct EditorView: View {
    @EnvironmentObject private var store: NotariumStore
    let chapterId: String
    let pageId: String
    @Binding var navPath: [NotesRoute]

    @State private var newTodoText = ""
    @State private var showCopySheet = false

    private var chapter: Chapter? {
        store.data.chapters.first { $0.id == chapterId }
    }

    private var page: Page? {
        chapter?.pages.first { $0.id == pageId }
    }

    var body: some View {
        let p = store.palette
        let scale = store.uiScale

        ZStack {
            p.cream.ignoresSafeArea()

            if let chapter, let page {
                ScrollView {
                    VStack(alignment: .leading, spacing: 16) {
                        // Přepínač Čistý text vs. Seznam úkolů + indikátor
                        HStack {
                            HStack(spacing: 4) {
                                ModeButton(
                                    title: "Čistý text",
                                    icon: "doc.text",
                                    selected: page.type == .text,
                                    palette: p,
                                    scale: scale
                                ) {
                                    store.setPageType(chapterId: chapter.id, pageId: page.id, type: .text)
                                }
                                .accessibilityIdentifier("mode_text_btn")
                                ModeButton(
                                    title: "Seznam úkolů",
                                    icon: "checkmark.circle",
                                    selected: page.type == .todo,
                                    palette: p,
                                    scale: scale
                                ) {
                                    store.setPageType(chapterId: chapter.id, pageId: page.id, type: .todo)
                                }
                                .accessibilityIdentifier("mode_todo_btn")
                            }
                            .padding(4)
                            .background(p.beige, in: RoundedRectangle(cornerRadius: 12))
                            .overlay(RoundedRectangle(cornerRadius: 12).stroke(p.sand, lineWidth: 1))

                            Spacer()
                            SyncDotView(status: store.syncStatus, palette: p, scale: scale)
                        }

                        // Nadpis stránky
                        TextField(
                            "Název stránky...",
                            text: Binding(
                                get: { page.title },
                                set: { val in
                                    store.updatePage(chapterId: chapter.id, pageId: page.id) { pg, _ in pg.title = val }
                                }
                            )
                        )
                        .font(.system(size: 25 * scale, weight: .bold))
                        .foregroundStyle(p.accent)
                        .accessibilityIdentifier("editor_title_input")

                        Divider().overlay(p.accent.opacity(0.3))

                        if page.type == .text {
                            // Dynamicky rostoucí textový editor (žádná fixní výška!)
                            ZStack(alignment: .topLeading) {
                                if page.content.isEmpty {
                                    Text("Začněte psát svou poznámku...")
                                        .font(.system(size: 16 * scale))
                                        .foregroundStyle(p.textMuted.opacity(0.55))
                                        .padding(.top, 8)
                                        .padding(.leading, 4)
                                }
                                TextField(
                                    "",
                                    text: Binding(
                                        get: { page.content },
                                        set: { val in
                                            store.updatePage(chapterId: chapter.id, pageId: page.id) { pg, _ in pg.content = val }
                                        }
                                    ),
                                    axis: .vertical
                                )
                                .font(.system(size: 16 * scale))
                                .lineSpacing(6)
                                .foregroundStyle(p.textPrimary)
                                .frame(minHeight: 320, alignment: .topLeading)
                                .accessibilityIdentifier("editor_plain_text")
                            }
                        } else {
                            // Seznam úkolů (To-Do)
                            VStack(spacing: 10) {
                                ForEach(page.todos) { todo in
                                    HStack(spacing: 12) {
                                        Button {
                                            store.toggleTodo(chapterId: chapter.id, pageId: page.id, todoId: todo.id)
                                        } label: {
                                            ZStack {
                                                RoundedRectangle(cornerRadius: 7)
                                                    .fill(todo.done ? p.accent : p.surface)
                                                    .frame(width: 24, height: 24)
                                                    .overlay(
                                                        RoundedRectangle(cornerRadius: 7)
                                                            .stroke(todo.done ? p.accent : p.textMuted.opacity(0.5), lineWidth: 1.5)
                                                    )
                                                if todo.done {
                                                    Image(systemName: "checkmark")
                                                        .font(.system(size: 12, weight: .bold))
                                                        .foregroundStyle(.white)
                                                }
                                            }
                                        }
                                        .buttonStyle(.plain)

                                        TextField(
                                            "Úkol...",
                                            text: Binding(
                                                get: { todo.text },
                                                set: { val in
                                                    store.updateTodoText(chapterId: chapter.id, pageId: page.id, todoId: todo.id, text: val)
                                                }
                                            )
                                        )
                                        .font(.system(size: 16 * scale))
                                        .foregroundStyle(todo.done ? p.textMuted : p.textPrimary)
                                        .strikethrough(todo.done, color: p.textMuted)

                                        Button {
                                            store.deleteTodo(chapterId: chapter.id, pageId: page.id, todoId: todo.id)
                                        } label: {
                                            Image(systemName: "xmark")
                                                .font(.system(size: 13, weight: .medium))
                                                .foregroundStyle(p.textMuted)
                                                .frame(width: 28, height: 28)
                                        }
                                        .buttonStyle(.plain)
                                    }
                                    .padding(.vertical, 2)
                                }

                                // Přidat nový úkol (Enter / +)
                                HStack(spacing: 12) {
                                    Button {
                                        addNewTodo(chapterId: chapter.id, pageId: page.id)
                                    } label: {
                                        ZStack {
                                            RoundedRectangle(cornerRadius: 7)
                                                .stroke(p.accent.opacity(0.6), lineWidth: 1.5)
                                                .frame(width: 24, height: 24)
                                            Image(systemName: "plus")
                                                .font(.system(size: 13, weight: .bold))
                                                .foregroundStyle(p.accent)
                                        }
                                    }
                                    .buttonStyle(.plain)

                                    TextField("Přidat úkol a stisknout Enter...", text: $newTodoText)
                                        .font(.system(size: 16 * scale))
                                        .foregroundStyle(p.textPrimary)
                                        .submitLabel(.done)
                                        .onSubmit {
                                            addNewTodo(chapterId: chapter.id, pageId: page.id)
                                        }
                                        .accessibilityIdentifier("new_todo_input")
                                }
                                .padding(.top, 6)
                            }
                        }
                    }
                    .padding(.horizontal, 20)
                    .padding(.top, 16)
                    .padding(.bottom, 120)
                }
                .scrollDismissesKeyboard(.interactively)
                .toolbar {
                    ToolbarItem(placement: .principal) {
                        VStack(spacing: 1) {
                            Text("\(chapter.title) >")
                                .font(.system(size: 11 * scale, weight: .medium))
                                .foregroundStyle(p.accent)
                                .lineLimit(1)
                            Text(page.title.isEmpty ? "Bez názvu" : page.title)
                                .font(.system(size: 15 * scale, weight: .bold))
                                .foregroundStyle(p.textPrimary)
                                .lineLimit(1)
                        }
                    }
                    ToolbarItemGroup(placement: .topBarTrailing) {
                        Button {
                            store.togglePinPage(chapterId: chapter.id, pageId: page.id)
                        } label: {
                            Image(systemName: page.pinned ? "pin.fill" : "pin")
                                .foregroundStyle(page.pinned ? p.accent : p.textMuted)
                        }
                        .accessibilityIdentifier("top_bar_pin_btn")

                        Menu {
                            Button(
                                page.pinned ? "Odepnout z první pozice" : "Připnout navrch (Pin up)",
                                systemImage: page.pinned ? "pin.slash" : "pin.fill"
                            ) {
                                store.togglePinPage(chapterId: chapter.id, pageId: page.id)
                            }
                            Button("Zkopírovat do vybrané kapitoly", systemImage: "doc.on.doc") {
                                showCopySheet = true
                            }
                            Divider()
                            Button("Přesunout do archivu", systemImage: "archivebox") {
                                store.archivePage(chapterId: chapter.id, pageId: page.id)
                                if !navPath.isEmpty { navPath.removeLast() }
                            }
                            Button("Přesunout do koše", systemImage: "trash", role: .destructive) {
                                store.trashPage(chapterId: chapter.id, pageId: page.id)
                                if !navPath.isEmpty { navPath.removeLast() }
                            }
                        } label: {
                            Image(systemName: "ellipsis.circle")
                                .foregroundStyle(p.textMuted)
                        }
                        .accessibilityIdentifier("top_bar_more_btn")
                    }
                }
                .sheet(isPresented: $showCopySheet) {
                    CopyPageSheet(sourceChapterId: chapter.id, page: page)
                }
            } else {
                EmptyStateCard(message: "Nebyla vybrána žádná stránka.", palette: p, scale: scale)
                    .padding(16)
            }
        }
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(p.beige, for: .navigationBar)
        .toolbarBackground(.visible, for: .navigationBar)
    }

    private func addNewTodo(chapterId: String, pageId: String) {
        let trimmed = newTodoText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        store.addTodo(chapterId: chapterId, pageId: pageId, text: trimmed)
        newTodoText = ""
    }
}

private struct ModeButton: View {
    let title: String
    let icon: String
    let selected: Bool
    let palette: NotariumPalette
    let scale: Double
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 5) {
                Image(systemName: icon)
                    .font(.system(size: 12, weight: .semibold))
                Text(title)
                    .font(.system(size: 12 * scale, weight: .semibold))
            }
            .foregroundStyle(selected ? palette.accent : palette.textMuted)
            .padding(.horizontal, 10)
            .padding(.vertical, 6)
            .background(selected ? palette.surface : .clear, in: RoundedRectangle(cornerRadius: 8))
        }
        .buttonStyle(.plain)
    }
}
