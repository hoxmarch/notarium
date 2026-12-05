import Foundation

public enum VaultConfig {
    public static let apiBase = "https://api.github.com"
    public static let defaultRepo = "hoxmarch/vault-notarium"
    public static let vaultFilePath = "notarium-vault.enc.json"

    public static func normalizeRepo(_ raw: String) -> String {
        var s = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if let r = s.range(of: "^https?://github\\.com/", options: [.regularExpression, .caseInsensitive]) {
            s.removeSubrange(r)
        }
        if let r = s.range(of: "\\.git$", options: [.regularExpression, .caseInsensitive]) {
            s.removeSubrange(r)
        }
        return s.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
    }

    public static func isValidRepo(_ repo: String) -> Bool {
        repo.range(of: "^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$", options: .regularExpression) != nil
    }
}

public struct VaultCredentials: Equatable {
    public var repo: String
    public var token: String
    public var passphrase: String

    public init(repo: String = VaultConfig.defaultRepo, token: String = "", passphrase: String = "") {
        self.repo = repo
        self.token = token
        self.passphrase = passphrase
    }

    public var isReady: Bool {
        VaultConfig.isValidRepo(repo) && !token.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && !passphrase.isEmpty
    }
}

public enum VaultSyncError: LocalizedError {
    case unauthenticated
    case conflict
    case httpError(String)

    public var errorDescription: String? {
        switch self {
        case .unauthenticated: return "GitHub trezor není připojen."
        case .conflict: return "SYNC_CONFLICT"
        case .httpError(let msg): return msg
        }
    }
}

public actor GitHubVaultProvider {
    private let session: URLSession
    private var cachedFileSha: String?

    public init() {
        let cfg = URLSessionConfiguration.ephemeral
        cfg.requestCachePolicy = .reloadIgnoringLocalCacheData
        cfg.timeoutIntervalForRequest = 20
        self.session = URLSession(configuration: cfg)
    }

    public func clearCachedSha() {
        cachedFileSha = nil
    }

    public func readRemote(credentials: VaultCredentials) async throws -> NotariumData? {
        guard credentials.isReady else { throw VaultSyncError.unauthenticated }
        let urlStr = "\(VaultConfig.apiBase)/repos/\(credentials.repo)/contents/\(VaultConfig.vaultFilePath)"
        guard let url = URL(string: urlStr) else {
            throw VaultSyncError.httpError("Neplatná adresa repozitáře.")
        }

        let (data, resp) = try await session.data(for: makeRequest(url: url, method: "GET", token: credentials.token))
        guard let http = resp as? HTTPURLResponse else {
            throw VaultSyncError.httpError("Neplatná odpověď serveru.")
        }

        if http.statusCode == 404 {
            try await verifyRepoAccessible(credentials: credentials)
            cachedFileSha = nil
            return nil
        }

        guard (200...299).contains(http.statusCode) else {
            throw VaultSyncError.httpError(formatError(op: "GitHub Vault čtení", code: http.statusCode, data: data, repo: credentials.repo))
        }

        guard let meta = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw VaultSyncError.httpError("Neplatná JSON odpověď z GitHub API.")
        }

        let sha = (meta["sha"] as? String).flatMap { $0.isEmpty ? nil : $0 }
        cachedFileSha = sha

        var contentB64 = (meta["content"] as? String) ?? ""
        if contentB64.isEmpty, let sha {
            // Fallback pro soubory > 1 MB (Git Blobs API)
            let blobURL = URL(string: "\(VaultConfig.apiBase)/repos/\(credentials.repo)/git/blobs/\(sha)")!
            let (blobData, blobResp) = try await session.data(for: makeRequest(url: blobURL, method: "GET", token: credentials.token))
            guard let blobHTTP = blobResp as? HTTPURLResponse, (200...299).contains(blobHTTP.statusCode) else {
                let code = (blobResp as? HTTPURLResponse)?.statusCode ?? 0
                throw VaultSyncError.httpError(formatError(op: "GitHub Vault blob čtení", code: code, data: blobData, repo: credentials.repo))
            }
            if let blobObj = try? JSONSerialization.jsonObject(with: blobData) as? [String: Any] {
                contentB64 = (blobObj["content"] as? String) ?? ""
            }
        }

        let cleanB64 = contentB64.replacingOccurrences(of: "\\s+", with: "", options: .regularExpression)
        guard !cleanB64.isEmpty, let rawEnvelopeData = Data(base64Encoded: cleanB64),
              let envelopeText = String(data: rawEnvelopeData, encoding: .utf8)?.trimmingCharacters(in: .whitespacesAndNewlines),
              !envelopeText.isEmpty else {
            return nil
        }

        let decryptedJSON = try NotariumCrypto.decryptJSON(envelopeText, passphrase: credentials.passphrase)
        return try NotariumJSONCodec.decode(decryptedJSON)
    }

    public func writeRemote(_ data: NotariumData, credentials: VaultCredentials) async throws {
        guard credentials.isReady else { throw VaultSyncError.unauthenticated }
        let plainJSON = try NotariumJSONCodec.encode(data)
        let encryptedEnvelope = try NotariumCrypto.encryptJSON(plainJSON, passphrase: credentials.passphrase)
        let b64Content = Data(encryptedEnvelope.utf8).base64EncodedString()

        var body: [String: Any] = [
            "message": "Notarium E2EE sync (\(NotariumDate.nowISO()))",
            "content": b64Content
        ]
        if let sha = cachedFileSha {
            body["sha"] = sha
        }

        let urlStr = "\(VaultConfig.apiBase)/repos/\(credentials.repo)/contents/\(VaultConfig.vaultFilePath)"
        guard let url = URL(string: urlStr) else {
            throw VaultSyncError.httpError("Neplatná adresa repozitáře.")
        }

        var req = makeRequest(url: url, method: "PUT", token: credentials.token)
        req.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        req.httpBody = try JSONSerialization.data(withJSONObject: body)

        let (respData, resp) = try await session.data(for: req)
        guard let http = resp as? HTTPURLResponse else {
            throw VaultSyncError.httpError("Neplatná odpověď serveru.")
        }

        if http.statusCode == 409 || http.statusCode == 422 {
            throw VaultSyncError.conflict
        }
        guard (200...299).contains(http.statusCode) else {
            throw VaultSyncError.httpError(formatError(op: "GitHub Vault zápis", code: http.statusCode, data: respData, repo: credentials.repo))
        }

        if let json = try? JSONSerialization.jsonObject(with: respData) as? [String: Any],
           let content = json["content"] as? [String: Any],
           let newSha = content["sha"] as? String, !newSha.isEmpty {
            cachedFileSha = newSha
        }
    }

    private func verifyRepoAccessible(credentials: VaultCredentials) async throws {
        let url = URL(string: "\(VaultConfig.apiBase)/repos/\(credentials.repo)")!
        let (data, resp) = try await session.data(for: makeRequest(url: url, method: "GET", token: credentials.token))
        guard let http = resp as? HTTPURLResponse, (200...299).contains(http.statusCode) else {
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
            throw VaultSyncError.httpError(formatError(op: "Repozitář \(credentials.repo) není dostupný", code: code, data: data, repo: credentials.repo))
        }
    }

    private func makeRequest(url: URL, method: String, token: String) -> URLRequest {
        var req = URLRequest(url: url)
        req.httpMethod = method
        req.cachePolicy = .reloadIgnoringLocalCacheData
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        req.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
        req.setValue("2022-11-28", forHTTPHeaderField: "X-GitHub-Api-Version")
        return req
    }

    private func formatError(op: String, code: Int, data: Data, repo: String) -> String {
        if code == 401 { return "\(op) (401): Neplatný nebo expirovaný GitHub token." }
        if code == 403 { return "\(op) (403): Token nemá oprávnění Contents (Read and write) pro \(repo)." }
        if let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
           let msg = json["message"] as? String, !msg.isEmpty {
            return "\(op) (\(code)): \(msg)"
        }
        return "\(op) (\(code))"
    }
}
