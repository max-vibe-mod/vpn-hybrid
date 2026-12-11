import Foundation

public enum AppGroup {
    public static var containerURL: URL? {
        FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: HybridConstants.appGroupId)
    }

    public static func fileURL(_ name: String) -> URL? {
        containerURL?.appendingPathComponent(name)
    }

    public static func writeConfig(_ json: String) throws {
        guard let url = fileURL(HybridConstants.configFileName) else {
            throw AppGroupError.missingContainer
        }
        try json.data(using: .utf8)?.write(to: url, options: .atomic)
    }

    public static func readConfig() throws -> String {
        guard let url = fileURL(HybridConstants.configFileName) else {
            throw AppGroupError.missingContainer
        }
        return try String(contentsOf: url, encoding: .utf8)
    }

    public static func writeVault(_ vault: Vault) throws {
        guard let url = fileURL(HybridConstants.vaultFileName) else {
            throw AppGroupError.missingContainer
        }
        let data = try JSONEncoder().encode(vault)
        try data.write(to: url, options: .atomic)
    }

    public static func readVault() -> Vault {
        guard let url = fileURL(HybridConstants.vaultFileName),
              let data = try? Data(contentsOf: url),
              let vault = try? JSONDecoder().decode(Vault.self, from: data)
        else {
            return Vault()
        }
        return vault
    }
}

public enum AppGroupError: Error {
    case missingContainer
}
