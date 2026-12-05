import CommonCrypto
import CryptoKit
import Foundation

public struct NotariumEncryptedEnvelope: Codable, Equatable {
    public let v: Int
    public let alg: String
    public let kdf: String
    public let iterations: Int
    public let salt: String
    public let iv: String
    public let ciphertext: String
}

public enum NotariumCryptoError: LocalizedError {
    case emptyPassphrase
    case invalidEnvelope
    case keyDerivationFailed
    case decryptionFailed

    public var errorDescription: String? {
        switch self {
        case .emptyPassphrase:
            return "Zadejte šifrovací heslo (passphrase)."
        case .invalidEnvelope:
            return "Soubor v trezoru nemá platný šifrovaný formát Notarium E2EE v1."
        case .keyDerivationFailed:
            return "Nepodařilo se odvodit šifrovací klíč PBKDF2."
        case .decryptionFailed:
            return "Nepodařilo se rozšifrovat zálohu – nesprávné šifrovací heslo nebo poškozený soubor."
        }
    }
}

/// End-to-End šifrování (AES-256-GCM + PBKDF2-HMAC-SHA256, 310 000 iterací).
/// 100% binárně kompatibilní s Web Crypto API (index.html) i Androidem (NotariumCrypto.kt).
public enum NotariumCrypto {
    public static let version = 1
    public static let alg = "AES-256-GCM"
    public static let kdf = "PBKDF2-SHA256"
    public static let defaultIterations = 310_000
    private static let saltBytes = 16
    private static let ivBytes = 12
    private static let gcmTagBytes = 16

    public static func encryptJSON(_ plaintextJSON: String, passphrase: String, iterations: Int = defaultIterations) throws -> String {
        guard !passphrase.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            throw NotariumCryptoError.emptyPassphrase
        }
        let salt = randomBytes(count: saltBytes)
        let iv = randomBytes(count: ivBytes)
        let key = try deriveKey(passphrase: passphrase, salt: salt, iterations: iterations)
        let nonce = try AES.GCM.Nonce(data: iv)
        let sealed = try AES.GCM.seal(Data(plaintextJSON.utf8), using: key, nonce: nonce)

        // Web Crypto API i Java AES/GCM ukládají ciphertext || 16B tag
        var ctAndTag = Data(capacity: sealed.ciphertext.count + sealed.tag.count)
        ctAndTag.append(sealed.ciphertext)
        ctAndTag.append(sealed.tag)

        let envelope = NotariumEncryptedEnvelope(
            v: version,
            alg: alg,
            kdf: kdf,
            iterations: iterations,
            salt: salt.base64EncodedString(),
            iv: iv.base64EncodedString(),
            ciphertext: ctAndTag.base64EncodedString()
        )
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .withoutEscapingSlashes]
        let raw = try encoder.encode(envelope)
        return String(data: raw, encoding: .utf8) ?? "{}"
    }

    public static func decryptJSON(_ envelopeJSON: String, passphrase: String) throws -> String {
        guard !passphrase.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            throw NotariumCryptoError.emptyPassphrase
        }
        guard let envData = envelopeJSON.data(using: .utf8),
              let envelope = try? JSONDecoder().decode(NotariumEncryptedEnvelope.self, from: envData),
              envelope.v == version,
              envelope.alg == alg,
              envelope.kdf == kdf,
              envelope.iterations > 0 else {
            throw NotariumCryptoError.invalidEnvelope
        }

        let cleanB64: (String) -> Data? = { str in
            Data(base64Encoded: str.replacingOccurrences(of: "\\s+", with: "", options: .regularExpression))
        }

        guard let salt = cleanB64(envelope.salt),
              let iv = cleanB64(envelope.iv),
              let ctAndTag = cleanB64(envelope.ciphertext),
              ctAndTag.count > gcmTagBytes else {
            throw NotariumCryptoError.decryptionFailed
        }

        do {
            let key = try deriveKey(passphrase: passphrase, salt: salt, iterations: envelope.iterations)
            let nonce = try AES.GCM.Nonce(data: iv)
            let ct = ctAndTag.prefix(ctAndTag.count - gcmTagBytes)
            let tag = ctAndTag.suffix(gcmTagBytes)
            let box = try AES.GCM.SealedBox(nonce: nonce, ciphertext: ct, tag: tag)
            let plainData = try AES.GCM.open(box, using: key)
            guard let text = String(data: plainData, encoding: .utf8) else {
                throw NotariumCryptoError.decryptionFailed
            }
            return text
        } catch {
            throw NotariumCryptoError.decryptionFailed
        }
    }

    private static func randomBytes(count: Int) -> Data {
        var bytes = [UInt8](repeating: 0, count: count)
        let status = SecRandomCopyBytes(kSecRandomDefault, count, &bytes)
        if status != errSecSuccess {
            for i in 0..<count { bytes[i] = UInt8.random(in: 0...255) }
        }
        return Data(bytes)
    }

    private static func deriveKey(passphrase: String, salt: Data, iterations: Int) throws -> SymmetricKey {
        let passwordData = Data(passphrase.utf8)
        var derivedKey = [UInt8](repeating: 0, count: 32)
        let result = passwordData.withUnsafeBytes { passRaw in
            salt.withUnsafeBytes { saltRaw in
                CCKeyDerivationPBKDF(
                    CCPBKDFAlgorithm(kCCPBKDF2),
                    passRaw.bindMemory(to: Int8.self).baseAddress,
                    passwordData.count,
                    saltRaw.bindMemory(to: UInt8.self).baseAddress,
                    salt.count,
                    CCPseudoRandomAlgorithm(kCCPRFHmacAlgSHA256),
                    UInt32(iterations),
                    &derivedKey,
                    derivedKey.count
                )
            }
        }
        guard result == kCCSuccess else {
            throw NotariumCryptoError.keyDerivationFailed
        }
        return SymmetricKey(data: Data(derivedKey))
    }
}
