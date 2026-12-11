import Foundation

// Wire types of docs/claude-bridge-protocol.md (version 2). The watch app parses exactly this JSON.

public enum SessionStatus: String, Codable, Sendable {
    case working, waiting, idle, ended
}

public struct PendingPermission: Codable, Equatable, Sendable {
    public let id: String
    public let tool: String
    public let summary: String
    public let createdAt: Int
    public let expiresAt: Int
    /// True only when `summary` is the whole command or path, untruncated. Only then may a
    /// small screen offer to allow it.
    public let complete: Bool
    public init(id: String, tool: String, summary: String, createdAt: Int, expiresAt: Int, complete: Bool) {
        self.id = id; self.tool = tool; self.summary = summary; self.createdAt = createdAt; self.expiresAt = expiresAt
        self.complete = complete
    }

    /// Tools whose summary can show everything that is being asked.
    public static let reviewableTools: Set<String> = ["Bash", "Write", "Edit", "MultiEdit", "NotebookEdit"]

    /// Whether a screen that shows only `tool` and `summary` shows enough to allow the request.
    public var canAllowFromSummary: Bool { complete && Self.reviewableTools.contains(tool) }
}

public struct SessionState: Codable, Equatable, Sendable, Identifiable {
    public let id: String
    public let title: String
    public let project: String
    public let status: SessionStatus
    public let activity: String?
    public let lastMessage: String
    public let updatedAt: Int
    public let pending: PendingPermission?

    enum CodingKeys: String, CodingKey { case id, title, project, status, activity, lastMessage, updatedAt, pending }

    // `activity` and `pending` are always present, as `null` when empty.
    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(title, forKey: .title)
        try c.encode(project, forKey: .project)
        try c.encode(status, forKey: .status)
        try c.encode(activity, forKey: .activity)
        try c.encode(lastMessage, forKey: .lastMessage)
        try c.encode(updatedAt, forKey: .updatedAt)
        try c.encode(pending, forKey: .pending)
    }
}

public struct BridgeState: Codable, Equatable, Sendable {
    public let seq: Int
    public let serverTime: Int
    public let sessions: [SessionState]

    public func json() -> Data {
        (try? JSONEncoder().encode(self)) ?? Data("{}".utf8)
    }
}

public enum PermissionBehavior: String, Sendable {
    case allow, deny
}

/// The fields of a Claude Code hook payload the bridge uses. Everything else is ignored.
public struct HookEvent: Equatable, Sendable {
    public var name: String
    public var sessionID: String
    public var cwd: String?
    public var prompt: String?
    public var toolName: String?
    public var command: String?
    public var filePath: String?
    public var notificationType: String?
    public var message: String?
    public var lastAssistantMessage: String?
    /// Why a `SessionStart` was sent: `startup`, `resume`, `clear` or `compact`.
    public var source: String?
    /// The session's transcript file, as the hook reports it.
    public var transcriptPath: String?
    /// Read from the transcript by the server before the store sees the event.
    public var transcript: TranscriptInfo?

    /// nil unless the body is a JSON object with string `hook_event_name` and `session_id`.
    public static func parse(_ data: Data) -> HookEvent? {
        guard let o = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              let name = o["hook_event_name"] as? String, !name.isEmpty,
              let session = o["session_id"] as? String, !session.isEmpty, session.count <= 200 else { return nil }
        let input = o["tool_input"] as? [String: Any]
        return HookEvent(
            name: name, sessionID: session,
            cwd: o["cwd"] as? String,
            prompt: o["prompt"] as? String,
            toolName: o["tool_name"] as? String,
            command: input?["command"] as? String,
            filePath: (input?["file_path"] as? String) ?? (input?["notebook_path"] as? String),
            notificationType: o["notification_type"] as? String,
            message: o["message"] as? String,
            lastAssistantMessage: o["last_assistant_message"] as? String,
            source: o["source"] as? String,
            transcriptPath: o["transcript_path"] as? String)
    }
}
