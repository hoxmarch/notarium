import SwiftUI
import UniformTypeIdentifiers

struct JSONBackupDocument: FileDocument {
    static var readableContentTypes: [UTType] { [.json] }
    var text: String

    init(text: String) { self.text = text }

    init(configuration: ReadConfiguration) throws {
        if let data = configuration.file.regularFileContents,
           let str = String(data: data, encoding: .utf8) {
            self.text = str
        } else {
            self.text = "{}"
        }
    }

    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: Data(text.utf8))
    }
}

struct SettingsView: View {
    @EnvironmentObject private var store: NotariumStore

    @State private var repoInput = VaultConfig.defaultRepo
    @State private var tokenInput = ""
    @State private var passphraseInput = ""
    @State private var showExporter = false
    @State private var showImporter = false
    @State private var exportDoc = JSONBackupDocument(text: "{}")
    @State private var backupFeedback: String? = nil

    var body: some View {
        let p = store.palette
        let scale = store.uiScale

        ZStack {
            p.cream.ignoresSafeArea()

            ScrollView {
                VStack(spacing: 14) {
                    // 1. Barevné téma
                    SettingsCard(title: "Barevné téma", subtitle: "Pastelová paleta pro pohodlné psaní", palette: p, scale: scale) {
                        LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 8) {
                            ForEach(NotariumThemeMode.allCases) { mode in
                                let mp = NotariumPalette.forMode(mode)
                                let selected = store.data.theme == mode
                                Button {
                                    store.selectTheme(mode)
                                } label: {
                                    HStack(spacing: 8) {
                                        HStack(spacing: 0) {
                                            mp.cream
                                            mp.accent
                                        }
                                        .frame(width: 28, height: 28)
                                        .clipShape(Circle())
                                        .overlay(Circle().stroke(.black.opacity(0.12), lineWidth: 1))

                                        Text(mode.label)
                                            .font(.system(size: 12 * scale, weight: .semibold))
                                            .foregroundStyle(p.textPrimary)
                                            .lineLimit(2)
                                            .multilineTextAlignment(.leading)
                                        Spacer()
                                    }
                                    .padding(10)
                                    .background(p.surface, in: RoundedRectangle(cornerRadius: 12))
                                    .overlay(
                                        RoundedRectangle(cornerRadius: 12)
                                            .stroke(selected ? p.accent : p.sand, lineWidth: selected ? 2 : 1)
                                    )
                                }
                                .buttonStyle(.plain)
                                .accessibilityIdentifier("theme_\(mode.rawValue)")
                            }
                        }
                    }

                    // 2. Zvětšení UI
                    SettingsCard(title: "Zvětšení", subtitle: "Měřítko textů a rozhraní aplikace", palette: p, scale: scale) {
                        VStack(spacing: 8) {
                            HStack {
                                Text("Aktuální velikost")
                                    .font(.system(size: 12 * scale))
                                    .foregroundStyle(p.textMuted)
                                Spacer()
                                Text("\(Int(round(store.uiScale * 100))) %")
                                    .font(.system(size: 13 * scale, weight: .bold))
                                    .foregroundStyle(p.accent)
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 3)
                                    .background(p.accent.opacity(0.14), in: RoundedRectangle(cornerRadius: 8))
                            }

                            Slider(
                                value: Binding(
                                    get: { store.uiScale },
                                    set: { store.setUIScale($0) }
                                ),
                                in: 0.85...1.40,
                                step: 0.05
                            )
                            .tint(p.accent)

                            HStack {
                                Text("85 %").font(.system(size: 11)).foregroundStyle(p.textMuted)
                                Spacer()
                                Button("100 % (výchozí)") {
                                    store.setUIScale(1.0)
                                }
                                .font(.system(size: 11, weight: .medium))
                                .foregroundStyle(p.accent)
                                Spacer()
                                Text("140 %").font(.system(size: 11)).foregroundStyle(p.textMuted)
                            }
                        }
                    }

                    // 3. Šifrovaný GitHub trezor (E2EE)
                    SettingsCard(title: "Šifrovaný GitHub trezor (E2EE)", subtitle: "AES-256-GCM + PBKDF2-SHA256 · trvalé přihlášení bez OAuth", palette: p, scale: scale) {
                        VStack(alignment: .leading, spacing: 10) {
                            Text(store.vaultConnected
                                 ? "Připojeno trvale: \(store.vaultRepo)/\(VaultConfig.vaultFilePath)"
                                 : "Nepřipojeno – zadejte privátní repozitář, GitHub token a šifrovací heslo.")
                                .font(.system(size: 12 * scale))
                                .foregroundStyle(p.textPrimary)

                            TextField("GitHub repozitář", text: $repoInput)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .padding(10)
                                .background(p.surface, in: RoundedRectangle(cornerRadius: 10))
                                .overlay(RoundedRectangle(cornerRadius: 10).stroke(p.sand, lineWidth: 1))

                            SecureField("GitHub Personal Access Token", text: $tokenInput)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .padding(10)
                                .background(p.surface, in: RoundedRectangle(cornerRadius: 10))
                                .overlay(RoundedRectangle(cornerRadius: 10).stroke(p.sand, lineWidth: 1))

                            SecureField("Šifrovací heslo (E2EE)", text: $passphraseInput)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .padding(10)
                                .background(p.surface, in: RoundedRectangle(cornerRadius: 10))
                                .overlay(RoundedRectangle(cornerRadius: 10).stroke(p.sand, lineWidth: 1))

                            Button {
                                store.connectVault(repoRaw: repoInput, tokenRaw: tokenInput, passphraseRaw: passphraseInput, rollbackOnFailure: false)
                            } label: {
                                Text("Uložit a synchronizovat")
                                    .font(.system(size: 13 * scale, weight: .semibold))
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 11)
                                    .foregroundStyle(.white)
                                    .background(p.accent, in: RoundedRectangle(cornerRadius: 12))
                            }
                            .accessibilityIdentifier("vault_save_connect_btn")

                            if store.vaultConnected {
                                HStack(spacing: 8) {
                                    Button {
                                        Task { await store.syncNow() }
                                    } label: {
                                        Label("Synchronizovat", systemImage: "arrow.triangle.2.circlepath")
                                            .font(.system(size: 12 * scale, weight: .semibold))
                                            .frame(maxWidth: .infinity)
                                            .padding(.vertical, 10)
                                            .foregroundStyle(p.textPrimary)
                                            .background(p.surface, in: RoundedRectangle(cornerRadius: 10))
                                            .overlay(RoundedRectangle(cornerRadius: 10).stroke(p.sand, lineWidth: 1))
                                    }

                                    Button(role: .destructive) {
                                        store.disconnectVault()
                                        tokenInput = ""
                                        passphraseInput = ""
                                    } label: {
                                        Text("Odpojit trezor")
                                            .font(.system(size: 12 * scale, weight: .semibold))
                                            .frame(maxWidth: .infinity)
                                            .padding(.vertical, 10)
                                            .foregroundStyle(p.danger)
                                            .background(p.surface, in: RoundedRectangle(cornerRadius: 10))
                                            .overlay(RoundedRectangle(cornerRadius: 10).stroke(p.sand, lineWidth: 1))
                                    }
                                }
                            }

                            if let msg = store.syncMessage {
                                Text(msg)
                                    .font(.system(size: 11 * scale))
                                    .foregroundStyle(p.textMuted)
                            }
                        }
                    }

                    // 4. Export & Import JSON
                    SettingsCard(title: "Záloha dat (.json)", subtitle: "Export a import kompatibilní s Webem i Androidem", palette: p, scale: scale) {
                        VStack(spacing: 10) {
                            Button {
                                exportDoc = JSONBackupDocument(text: store.exportJSONString())
                                showExporter = true
                            } label: {
                                Text("Stáhnout zálohu (.json)")
                                    .font(.system(size: 13 * scale, weight: .semibold))
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 11)
                                    .foregroundStyle(.white)
                                    .background(p.accent, in: RoundedRectangle(cornerRadius: 12))
                            }

                            Button {
                                showImporter = true
                            } label: {
                                Text("Importovat ze souboru (.json)")
                                    .font(.system(size: 13 * scale, weight: .semibold))
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 11)
                                    .foregroundStyle(p.textPrimary)
                                    .background(p.surface, in: RoundedRectangle(cornerRadius: 12))
                                    .overlay(RoundedRectangle(cornerRadius: 12).stroke(p.sand, lineWidth: 1))
                            }

                            if let fb = backupFeedback {
                                Text(fb)
                                    .font(.system(size: 12 * scale))
                                    .foregroundStyle(p.success)
                            }
                        }
                    }
                }
                .padding(16)
            }
        }
        .navigationTitle("Nastavení")
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(p.beige, for: .navigationBar)
        .toolbarBackground(.visible, for: .navigationBar)
        .onAppear {
            repoInput = store.vaultRepo
            tokenInput = store.vaultToken
            passphraseInput = store.vaultPassphrase
        }
        .fileExporter(
            isPresented: $showExporter,
            document: exportDoc,
            contentType: .json,
            defaultFilename: "notarium-zaloha"
        ) { result in
            switch result {
            case .success: backupFeedback = "Záloha JSON byla uložena."
            case .failure(let err): backupFeedback = "Chyba exportu: \(err.localizedDescription)"
            }
        }
        .fileImporter(
            isPresented: $showImporter,
            allowedContentTypes: [.json, .plainText]
        ) { result in
            switch result {
            case .success(let url):
                let granted = url.startAccessingSecurityScopedResource()
                defer { if granted { url.stopAccessingSecurityScopedResource() } }
                if let raw = try? String(contentsOf: url, encoding: .utf8) {
                    switch store.importJSONString(raw) {
                    case .success: backupFeedback = "Data byla úspěšně importována."
                    case .failure(let err): backupFeedback = "Chyba importu: \(err.localizedDescription)"
                    }
                } else {
                    backupFeedback = "Nepodařilo se přečíst vybraný soubor."
                }
            case .failure(let err):
                backupFeedback = "Chyba výběru souboru: \(err.localizedDescription)"
            }
        }
    }
}

private struct SettingsCard<Content: View>: View {
    let title: String
    let subtitle: String
    let palette: NotariumPalette
    let scale: Double
    @ViewBuilder let content: () -> Content

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(.system(size: 16 * scale, weight: .semibold))
                    .foregroundStyle(palette.textPrimary)
                Text(subtitle)
                    .font(.system(size: 12 * scale))
                    .foregroundStyle(palette.textMuted)
            }
            content()
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(palette.beige, in: RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(palette.sand, lineWidth: 1))
    }
}
