import Foundation

public struct Merchant247ProxyConfig: Equatable {
    public let baseURL: URL
    public let authTokenProvider: () async -> String?

    public init(baseURL: URL, authTokenProvider: @escaping () async -> String?) {
        self.baseURL = baseURL
        self.authTokenProvider = authTokenProvider
    }

    public static func == (lhs: Merchant247ProxyConfig, rhs: Merchant247ProxyConfig) -> Bool {
        lhs.baseURL == rhs.baseURL
    }
}

public enum Merchant247ApiError: LocalizedError {
    case invalidConfiguration(String)
    case httpError(code: Int, message: String)
    case decodingError(String)

    public var errorDescription: String? {
        switch self {
        case .invalidConfiguration(let msg): return msg
        case .httpError(_, let msg): return msg
        case .decodingError(let msg): return msg
        }
    }
}

public struct Merchant247Envelope<T: Decodable>: Decodable {
    public let statusCode: Int?
    public let status: Bool?
    public let message: String?
    public let data: T?

    enum CodingKeys: String, CodingKey {
        case statusCode = "status_code"
        case status
        case message
        case data
    }
}

public struct ProxyHealthResponse: Decodable {
    public let ok: Bool
    public let service: String
}

/// Shared async/await client calling the exact same `backend/merchant247-proxy` service as Android.
/// Any backend fix deployed to the proxy immediately resolves issues on both Android and iOS.
public final class Merchant247ApiClient {
    private let config: Merchant247ProxyConfig
    private let session: URLSession
    private let decoder: JSONDecoder

    public init(config: Merchant247ProxyConfig, session: URLSession = .shared) {
        self.config = config
        self.session = session
        self.decoder = JSONDecoder()
    }

    public var originURL: URL? {
        guard let scheme = config.baseURL.scheme, let host = config.baseURL.host, !host.isEmpty else {
            return nil
        }
        var comps = URLComponents()
        comps.scheme = scheme
        comps.host = host
        comps.port = config.baseURL.port
        return comps.url
    }

    // MARK: - Health & Shared Contract

    public func checkHealth() async throws -> ProxyHealthResponse {
        guard let root = originURL?.appendingPathComponent("health") else {
            throw Merchant247ApiError.invalidConfiguration("Invalid proxy base URL.")
        }
        var request = URLRequest(url: root)
        request.httpMethod = "GET"
        let (data, response) = try await session.data(for: request)
        try validate(response: response, data: data)
        return try decoder.decode(ProxyHealthResponse.self, from: data)
    }

    public func fetchSharedContract() async throws -> FinMoneySharedContract {
        guard let root = originURL?.appendingPathComponent("config/contract") else {
            throw Merchant247ApiError.invalidConfiguration("Invalid proxy base URL.")
        }
        var request = URLRequest(url: root)
        request.httpMethod = "GET"
        let (data, response) = try await session.data(for: request)
        try validate(response: response, data: data)
        return try decoder.decode(FinMoneySharedContract.self, from: data)
    }

    // MARK: - Wallet

    public func fetchWalletBalance() async throws -> Merchant247WalletBalance {
        let env: Merchant247Envelope<Merchant247WalletBalance> = try await send(
            method: "GET",
            path: "wallet/balance"
        )
        guard let balance = env.data else {
            throw Merchant247ApiError.httpError(code: env.statusCode ?? 500, message: env.message ?? "Unable to fetch wallet balance.")
        }
        return balance
    }

    // MARK: - Allowlisted Generic Proxy Request

    public func fetchJson(
        method: String,
        subPath: String,
        queryItems: [URLQueryItem] = [],
        body: [String: Any]? = nil,
        idempotencyKey: String? = nil
    ) async throws -> [String: Any] {
        var components = URLComponents(url: config.baseURL.appendingPathComponent(subPath.trimmingCharacters(in: CharacterSet(charactersIn: "/"))), resolvingAgainstBaseURL: false)
        if !queryItems.isEmpty {
            components?.queryItems = queryItems
        }
        guard let url = components?.url else {
            throw Merchant247ApiError.invalidConfiguration("Invalid endpoint path: \(subPath)")
        }

        var request = URLRequest(url: url)
        request.httpMethod = method.uppercased()
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        if let token = await config.authTokenProvider(), !token.isEmpty {
            request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        }
        if let idempotencyKey, !idempotencyKey.isEmpty {
            request.setValue(idempotencyKey, forHTTPHeaderField: "Idempotency-Key")
        }
        if let body, request.httpMethod != "GET" && request.httpMethod != "HEAD" {
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = try JSONSerialization.data(withJSONObject: body)
        }

        let (data, response) = try await session.data(for: request)
        try validate(response: response, data: data)
        guard let json = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw Merchant247ApiError.decodingError("Unexpected non-object JSON response.")
        }
        return json
    }

    // MARK: - BBPS / Recharge / CIBIL Helpers (matching server.js ALLOWED_ROUTES)

    public func fetchBbpsCategories() async throws -> [String: Any] {
        try await fetchJson(method: "GET", subPath: "bbps/categories")
    }

    public func fetchBbpsBill(payload: [String: Any]) async throws -> [String: Any] {
        try await fetchJson(method: "POST", subPath: "bbps/bill/fetch", body: payload)
    }

    public func payBbpsBill(payload: [String: Any], idempotencyKey: String) async throws -> [String: Any] {
        try await fetchJson(method: "POST", subPath: "bbps/bill/pay", body: payload, idempotencyKey: idempotencyKey)
    }

    public func fetchMobileOperators() async throws -> [String: Any] {
        try await fetchJson(method: "GET", subPath: "mobile-recharge/operators")
    }

    public func fetchCibilQuote() async throws -> [String: Any] {
        try await fetchJson(method: "GET", subPath: "cibil/quote")
    }

    // MARK: - Internal

    private func send<T: Decodable>(method: String, path: String) async throws -> T {
        let url = config.baseURL.appendingPathComponent(path)
        var request = URLRequest(url: url)
        request.httpMethod = method
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        if let token = await config.authTokenProvider(), !token.isEmpty {
            request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        }
        let (data, response) = try await session.data(for: request)
        try validate(response: response, data: data)
        do {
            return try decoder.decode(T.self, from: data)
        } catch {
            throw Merchant247ApiError.decodingError(error.localizedDescription)
        }
    }

    private func validate(response: URLResponse, data: Data) throws {
        guard let http = response as? HTTPURLResponse else { return }
        guard (200...299).contains(http.statusCode) else {
            let obj = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
            let msg = (obj?["message"] as? String) ?? "Request failed (HTTP \(http.statusCode))"
            throw Merchant247ApiError.httpError(code: http.statusCode, message: msg)
        }
    }
}
