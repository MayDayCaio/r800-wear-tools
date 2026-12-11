import Foundation
import Testing
@testable import RelojCore

/// A clock the tests move by hand.
final class TestClock: @unchecked Sendable {
    private let lock = NSLock()
    private var t: TimeInterval
    init(_ t: TimeInterval = 1_797_000_000) { self.t = t }
    var now: Date { lock.lock(); defer { lock.unlock() }; return Date(timeIntervalSince1970: t) }
    func advance(_ s: TimeInterval) { lock.lock(); t += s; lock.unlock() }
}

/// Permission ids the tests can name: p1, p2, …
final class TestIDs: @unchecked Sendable {
    private let lock = NSLock()
    private var n = 0
    func next() -> String { lock.lock(); defer { lock.unlock() }; n += 1; return "p\(n)" }
}

@Suite struct BridgeStoreTests {
    let clock = TestClock()

    private func store() -> BridgeStore {
        let ids = TestIDs()
        return BridgeStore(now: { [clock] in clock.now }, home: "/Users/me", newID: { ids.next() })
    }

    private func event(_ name: String, _ session: String = "s1", _ extra: [String: Any] = [:]) -> HookEvent {
        var o: [String: Any] = ["hook_event_name": name, "session_id": session, "cwd": "/Users/me/code/sinsin"]
        for (k, v) in extra { o[k] = v }
        return HookEvent.parse(try! JSONSerialization.data(withJSONObject: o))!
    }

    private func bash(_ command: String, _ session: String = "s1") -> HookEvent {
        event("PermissionRequest", session, ["tool_name": "Bash", "tool_input": ["command": command]])
    }

    // MARK: payload parsing

    @Test func parseReadsTheFieldsTheBridgeUses() {
        let e = event("PermissionRequest", "abc", ["tool_name": "Write", "tool_input": ["file_path": "/tmp/a/b.txt", "content": "x"]])
        #expect(e.name == "PermissionRequest")
        #expect(e.sessionID == "abc")
        #expect(e.cwd == "/Users/me/code/sinsin")
        #expect(e.toolName == "Write")
        #expect(e.filePath == "/tmp/a/b.txt")
    }

    @Test func parseRejectsAnythingThatIsNotAHookPayload() {
        #expect(HookEvent.parse(Data("not json".utf8)) == nil)
        #expect(HookEvent.parse(Data("[1,2]".utf8)) == nil)
        #expect(HookEvent.parse(Data("{\"hook_event_name\":\"Stop\"}".utf8)) == nil)
        #expect(HookEvent.parse(Data("{\"session_id\":\"x\"}".utf8)) == nil)
        #expect(HookEvent.parse(Data("{\"session_id\":7,\"hook_event_name\":\"Stop\"}".utf8)) == nil)
        // Wrong types in optional fields are ignored, not fatal.
        let e = HookEvent.parse(Data("{\"session_id\":\"x\",\"hook_event_name\":\"Stop\",\"cwd\":5,\"tool_input\":\"s\"}".utf8))
        #expect(e?.cwd == nil)
    }

    // MARK: the event table

    @Test func sessionStartCreatesAnIdleSession() {
        var s = store()
        #expect(s.handle(event("SessionStart")).outcome == .respond)
        let st = s.state()
        #expect(st.seq == 1)
        #expect(st.serverTime == 1_797_000_000)
        #expect(st.sessions.count == 1)
        let x = st.sessions[0]
        #expect(x.id == "s1")
        #expect(x.status == .idle)
        #expect(x.project == "sinsin")
        #expect(x.title == "")
        #expect(x.lastMessage == "")
        #expect(x.activity == nil)
        #expect(x.pending == nil)
        #expect(x.updatedAt == 1_797_000_000)
    }

    @Test func userPromptSubmitSetsWorkingAndTitlesOnce() {
        var s = store()
        _ = s.handle(event("UserPromptSubmit", "s1", ["prompt": "\n  Arregla el test de login  \nsegunda línea"]))
        #expect(s.state().sessions[0].status == .working)
        #expect(s.state().sessions[0].title == "Arregla el test de login")
        _ = s.handle(event("UserPromptSubmit", "s1", ["prompt": "otra cosa"]))
        #expect(s.state().sessions[0].title == "Arregla el test de login")
    }

    @Test func injectedPromptsNeverBecomeTheTitle() {
        var s = store()
        _ = s.handle(event("UserPromptSubmit", "s1", ["prompt": "<relay from=\"coordinator\" session=\"x\">\nhaz esto\n</relay>"]))
        #expect(s.state().sessions[0].title == "")
        _ = s.handle(event("UserPromptSubmit", "s1", ["prompt": "  <task-notification>…"]))
        #expect(s.state().sessions[0].title == "")
        _ = s.handle(event("UserPromptSubmit", "s1", ["prompt": "Arregla el login"]))
        #expect(s.state().sessions[0].title == "Arregla el login")
    }

    @Test func titleIsCutToSixtyCharacters() {
        var s = store()
        _ = s.handle(event("UserPromptSubmit", "s1", ["prompt": String(repeating: "ñ", count: 200)]))
        let t = s.state().sessions[0].title
        #expect(t.count == 60)
        #expect(t.hasSuffix("…"))
    }

    @Test func unknownSessionsAreCreatedOnFirstSight() {
        var s = store()
        _ = s.handle(event("PreToolUse", "new", ["tool_name": "Bash", "cwd": "/a/b/proj"]))
        let x = s.state().sessions[0]
        #expect(x.id == "new")
        #expect(x.project == "proj")
        #expect(x.status == .working)
        #expect(x.activity == "Bash")
    }

    @Test func preToolUseShortensMcpToolNames() {
        var s = store()
        _ = s.handle(event("PreToolUse", "s1", ["tool_name": "mcp__github__create_issue"]))
        #expect(s.state().sessions[0].activity == "create_issue")
    }

    @Test func aPermissionPromptNotificationSetsWaiting() {
        var s = store()
        _ = s.handle(event("UserPromptSubmit", "s1", ["prompt": "hola"]))
        _ = s.handle(event("Notification", "s1", ["notification_type": "permission_prompt", "message": "Claude needs your permission"]))
        let x = s.state().sessions[0]
        #expect(x.status == .waiting)
        #expect(x.lastMessage == "Claude needs your permission")
    }

    // Claude Code sends idle_prompt when a finished session has sat at its prompt for a while.
    // That session is idle: it keeps its last answer and can still take a prompt from the watch.
    @Test func anIdlePromptNotificationLeavesAFinishedSessionIdle() {
        var s = store()
        _ = s.handle(event("UserPromptSubmit", "s1", ["prompt": "hola"]))
        _ = s.handle(event("Stop", "s1", ["last_assistant_message": "hecho"]))
        let before = s.state()
        _ = s.handle(event("Notification", "s1", ["notification_type": "idle_prompt", "message": "Claude is waiting for your input"]))
        #expect(s.state() == before)
        #expect(s.beginPrompt(sessionID: "s1", text: "sigue") == .run(cwd: "/Users/me/code/sinsin"))
    }

    // A turn interrupted on the Mac sends no Stop; the idle prompt is what says it is over.
    @Test func anIdlePromptNotificationEndsATurnThatNeverSentStop() {
        var s = store()
        _ = s.handle(event("UserPromptSubmit", "s1", ["prompt": "hola"]))
        _ = s.handle(event("PreToolUse", "s1", ["tool_name": "Bash"]))
        _ = s.handle(event("Notification", "s1", ["notification_type": "idle_prompt", "message": "m"]))
        let x = s.state().sessions[0]
        #expect(x.status == .idle)
        #expect(x.activity == nil)
        #expect(x.lastMessage == "")
    }

    @Test func anIdlePromptNotificationCreatesAnIdleSession() {
        var s = store()
        _ = s.handle(event("Notification", "s1", ["notification_type": "idle_prompt", "message": "m"]))
        #expect(s.state().sessions.map(\.status) == [.idle])
    }

    // MARK: SessionStart on a known session

    // `claude -p --resume` announces itself with SessionStart before its UserPromptSubmit.
    @Test func sessionStartDoesNotInterruptARunTheBridgeStarted() {
        var s = store()
        _ = s.handle(event("SessionStart"))
        _ = s.beginPrompt(sessionID: "s1", text: "sigue")
        _ = s.handle(event("SessionStart", "s1", ["source": "resume"]))
        #expect(s.state().sessions[0].status == .working)
    }

    @Test func sessionStartAfterACompactionKeepsTheTurnGoing() {
        var s = store()
        _ = s.handle(event("UserPromptSubmit", "s1", ["prompt": "hola"]))
        _ = s.handle(event("PreToolUse", "s1", ["tool_name": "Bash"]))
        _ = s.handle(event("SessionStart", "s1", ["source": "compact"]))
        let x = s.state().sessions[0]
        #expect(x.status == .working)
        #expect(x.activity == "Bash")
    }

    @Test func sessionStartWithoutASourceKeepsALiveSessionAsItIs() {
        var s = store()
        _ = s.handle(event("UserPromptSubmit", "s1", ["prompt": "hola"]))
        _ = s.handle(event("SessionStart"))
        #expect(s.state().sessions[0].status == .working)
    }

    @Test func sessionStartRevivesAnEndedSession() {
        var s = store()
        _ = s.handle(event("SessionStart"))
        _ = s.handle(event("SessionEnd"))
        _ = s.handle(event("SessionStart", "s1", ["source": "resume"]))
        #expect(s.state().sessions[0].status == .idle)
    }

    // A session whose terminal died mid-turn never said Stop; opening it again starts clean.
    @Test func reopeningASessionOnTheMacClearsAStaleTurn() {
        for source in ["startup", "resume", "clear"] {
            var s = store()
            s.noteAPIActivity()
            _ = s.handle(event("UserPromptSubmit", "s1", ["prompt": "hola"]))
            _ = s.handle(bash("npm test"))
            let r = s.handle(event("SessionStart", "s1", ["source": source]))
            #expect(r.released == ["p1"], "\(source)")
            let x = s.state().sessions[0]
            #expect(x.status == .idle, "\(source)")
            #expect(x.pending == nil)
            #expect(x.activity == nil)
        }
    }

    // MARK: PostToolUse

    // The request expired, the dialog on the Mac was answered later: the tool that ran says so.
    @Test func aFinishedToolEndsTheWaitForAnAnswerGivenOnTheMac() {
        var s = store()
        s.noteAPIActivity()
        _ = s.handle(bash("npm test"))
        clock.advance(60)
        #expect(s.expirePermissions() == ["p1"])
        #expect(s.state().sessions[0].status == .waiting)
        _ = s.handle(event("PostToolUse", "s1", ["tool_name": "Bash"]))
        #expect(s.state().sessions[0].status == .working)
    }

    @Test func aFinishedToolDoesNotHideAnOpenRequest() {
        var s = store()
        s.noteAPIActivity()
        _ = s.handle(bash("npm test"))
        _ = s.handle(event("PostToolUse", "s1", ["tool_name": "Read"]))
        let x = s.state().sessions[0]
        #expect(x.status == .waiting)
        #expect(x.pending != nil)
    }

    // PostToolUse follows every tool; it is a state change only when it ends a wait.
    @Test func aFinishedToolIsOtherwiseNotAChange() {
        var s = store()
        _ = s.handle(event("UserPromptSubmit", "s1", ["prompt": "hola"]))
        _ = s.handle(event("PreToolUse", "s1", ["tool_name": "Read"]))
        let before = s.state()
        _ = s.handle(event("PostToolUse", "s1", ["tool_name": "Read"]))
        #expect(s.state() == before)
        _ = s.handle(event("Stop", "s1", ["last_assistant_message": "ok"]))
        let idle = s.state()
        _ = s.handle(event("PostToolUse", "s1", ["tool_name": "Read"]))
        #expect(s.state() == idle)
    }

    @Test func otherNotificationsChangeNothing() {
        var s = store()
        _ = s.handle(event("UserPromptSubmit", "s1", ["prompt": "hola"]))
        let before = s.state()
        _ = s.handle(event("Notification", "s1", ["notification_type": "auth_success", "message": "x"]))
        #expect(s.state() == before)
    }

    @Test func stopSetsIdleKeepsTheLastMessageAndClearsPending() {
        var s = store()
        s.noteAPIActivity()
        let held = s.handle(bash("npm test"))
        guard case .hold(let id) = held.outcome else { Issue.record("not held"); return }
        let r = s.handle(event("Stop", "s1", ["last_assistant_message": String(repeating: "a", count: 3000)]))
        #expect(r.outcome == .respond)
        #expect(r.released == [id])
        let x = s.state().sessions[0]
        #expect(x.status == .idle)
        #expect(x.lastMessage.count == 2000)
        #expect(x.pending == nil)
        #expect(x.activity == nil)
    }

    @Test func sessionEndSetsEnded() {
        var s = store()
        _ = s.handle(event("SessionStart"))
        _ = s.handle(event("SessionEnd"))
        #expect(s.state().sessions[0].status == .ended)
    }

    @Test func unknownEventsAreIgnored() {
        var s = store()
        #expect(s.handle(event("SubagentStop")).outcome == .respond)
        #expect(s.state().seq == 0)
        #expect(s.state().sessions.isEmpty)
    }

    @Test func seqGrowsByOnePerStateChange() {
        var s = store()
        _ = s.handle(event("SessionStart"))
        #expect(s.seq == 1)
        _ = s.handle(event("UserPromptSubmit", "s1", ["prompt": "x"]))
        #expect(s.seq == 2)
        _ = s.handle(event("PreToolUse", "s1", ["tool_name": "Read"]))
        #expect(s.seq == 3)
        _ = s.handle(event("Stop", "s1", ["last_assistant_message": "ok"]))
        #expect(s.seq == 4)
    }

    // MARK: PermissionRequest

    @Test func withoutAWatchListeningThePermissionIsAnsweredAtOnce() {
        var s = store()
        _ = s.handle(event("UserPromptSubmit", "s1", ["prompt": "x"]))
        let r = s.handle(bash("rm -rf build"))
        #expect(r.outcome == .respond)
        #expect(s.state().sessions[0].pending == nil)
        #expect(s.state().sessions[0].status == .working)
        #expect(s.nextExpiry == nil)
    }

    @Test func theListeningWindowIsNinetySeconds() {
        var s = store()
        #expect(!s.watchListening)
        s.noteAPIActivity()
        #expect(s.watchListening)
        clock.advance(90)
        #expect(s.watchListening)
        clock.advance(1)
        #expect(!s.watchListening)
        #expect(s.handle(bash("ls")).outcome == .respond)
    }

    @Test func aListeningWatchHoldsThePermission() {
        var s = store()
        s.noteAPIActivity()
        clock.advance(10)
        let r = s.handle(bash("npm test"))
        #expect(r.outcome == .hold(id: "p1"))
        let x = s.state().sessions[0]
        #expect(x.status == .waiting)
        #expect(x.pending == PendingPermission(id: "p1", tool: "Bash", summary: "npm test",
                                               createdAt: 1_797_000_010, expiresAt: 1_797_000_070, complete: true))
        #expect(s.nextExpiry == Date(timeIntervalSince1970: 1_797_000_070))
    }

    // Ids are random, so an answer meant for a request of an earlier bridge run finds nothing.
    @Test func permissionIdsAreTwelveRandomHexCharacters() {
        var s = BridgeStore(now: { [clock] in clock.now })
        s.noteAPIActivity()
        var seen = Set<String>()
        for i in 0..<50 {
            guard case .hold(let id) = s.handle(bash("ls", "s\(i)")).outcome else { Issue.record("not held"); return }
            #expect(id.count == 12)
            #expect(id.allSatisfy { "0123456789abcdef".contains($0) })
            #expect(s.state().sessions.contains { $0.pending?.id == id })
            seen.insert(id)
        }
        #expect(seen.count == 50)
        #expect(s.answerPermission(id: "p1", behavior: .allow) == nil)
    }

    // The generator may repeat itself; two open requests never share an id.
    @Test func anIdStillInUseIsNotGivenAgain() {
        let ids = ["aaaaaaaaaaaa", "aaaaaaaaaaaa", "bbbbbbbbbbbb"]
        let i = TestIDs()
        var s = BridgeStore(now: { [clock] in clock.now }, newID: { ids[Int(i.next().dropFirst())! - 1] })
        s.noteAPIActivity()
        #expect(s.handle(bash("one", "s1")).outcome == .hold(id: "aaaaaaaaaaaa"))
        #expect(s.handle(bash("two", "s2")).outcome == .hold(id: "bbbbbbbbbbbb"))
    }

    private func pending(_ tool: String, _ input: [String: Any]) -> PendingPermission? {
        var s = store()
        s.noteAPIActivity()
        #expect(s.handle(event("PermissionRequest", "s1", ["tool_name": tool, "tool_input": input])).outcome == .hold(id: "p1"))
        let x = s.state().sessions[0]
        #expect(x.status == .waiting)
        return x.pending
    }

    @Test func aBashSummaryIsTheCommandCutAtTheRight() {
        let short = pending("Bash", ["command": "npm test"])
        #expect(short?.summary == "npm test")
        #expect(short?.complete == true)

        let exact = String(repeating: "x", count: 120)
        #expect(pending("Bash", ["command": exact])?.summary == exact)
        #expect(pending("Bash", ["command": exact])?.complete == true)

        let long = pending("Bash", ["command": "rm " + String(repeating: "x", count: 500)])
        #expect(long?.summary == "rm " + String(repeating: "x", count: 116) + "…")
        #expect(long?.summary.count == 120)
        #expect(long?.complete == false)
    }

    // What the screen shows must be what runs: a command the summary had to reshape is not complete.
    @Test func aBashCommandThatCannotBeShownAsItIsIsNotComplete() {
        let lines = pending("Bash", ["command": "echo a\n  rm -rf b"])
        #expect(lines?.summary == "echo a rm -rf b")
        #expect(lines?.complete == false)
        #expect(pending("Bash", ["command": "echo a\tb"])?.complete == false)
        // Zero-width and bidi characters draw nothing or reorder what is drawn.
        let hidden = pending("Bash", ["command": "echo a\u{200B}b \u{202E}dcba"])
        #expect(hidden?.summary == "echo ab dcba")
        #expect(hidden?.complete == false)
        // Blank space around the command is not part of it; spaces inside are kept.
        let padded = pending("Bash", ["command": "  git commit -m \"a  b\"\n"])
        #expect(padded?.summary == "git commit -m \"a  b\"")
        #expect(padded?.complete == true)
        // No command at all: only the tool name, and nothing to review.
        #expect(pending("Bash", [:])?.summary == "Bash")
        #expect(pending("Bash", [:])?.complete == false)
        #expect(pending("Bash", ["command": " \n"])?.complete == false)
    }

    @Test func aFileSummaryIsThePathWithTheHomeFolderAsATilde() {
        for tool in ["Write", "Edit", "MultiEdit"] {
            let p = pending(tool, ["file_path": "/Users/me/code/sinsin/Notes.md"])
            #expect(p?.tool == tool)
            #expect(p?.summary == "~/code/sinsin/Notes.md", "\(tool)")
            #expect(p?.complete == true, "\(tool)")
        }
        let notebook = pending("NotebookEdit", ["notebook_path": "/Users/me/nb/a b.ipynb"])
        #expect(notebook?.summary == "~/nb/a b.ipynb")
        #expect(notebook?.complete == true)
        #expect(pending("Write", ["file_path": "/Users/me"])?.summary == "~")
        // Only the home folder itself becomes `~`, not a folder whose name starts like it.
        #expect(pending("Write", ["file_path": "/Users/melon/x"])?.summary == "/Users/melon/x")
        #expect(pending("Write", ["file_path": "/etc/hosts"])?.summary == "/etc/hosts")
        #expect(pending("Write", ["file_path": "/etc/hosts"])?.complete == true)
    }

    @Test func aLongPathIsCutAtTheLeft() {
        let tail = "/" + String(repeating: "d", count: 150) + "/main.swift"
        let p = pending("Edit", ["file_path": "/Users/me" + tail])
        #expect(p?.summary == "…" + String(("~" + tail).suffix(119)))
        #expect(p?.summary.count == 120)
        #expect(p?.summary.hasSuffix("/main.swift") == true)
        #expect(p?.complete == false)
        // 120 characters once the home folder is `~`: it fits whole.
        let fits = "/Users/me/" + String(repeating: "e", count: 118)
        #expect(pending("Edit", ["file_path": fits])?.summary == "~/" + String(repeating: "e", count: 118))
        #expect(pending("Edit", ["file_path": fits])?.complete == true)
    }

    @Test func aPathThatCannotBeShownAsItIsIsNotComplete() {
        #expect(pending("Write", ["file_path": "/tmp/a\nb"])?.summary == "/tmp/a b")
        #expect(pending("Write", ["file_path": "/tmp/a\nb"])?.complete == false)
        #expect(pending("Write", ["file_path": "/tmp/a\u{202E}b"])?.complete == false)
        // A relative path that starts with `~` would read as one under the home folder.
        #expect(pending("Write", ["file_path": "~/x"])?.summary == "~/x")
        #expect(pending("Write", ["file_path": "~/x"])?.complete == false)
        #expect(pending("Write", [:])?.summary == "Write")
        #expect(pending("Write", [:])?.complete == false)
    }

    // Held all the same: the watch can still deny what it cannot show whole.
    @Test func otherToolsShowTheirNameAndAreNeverComplete() {
        let p = pending("WebFetch", ["url": "https://example.com"])
        #expect(p?.summary == "WebFetch")
        #expect(p?.complete == false)
        let mcp = pending("mcp__" + String(repeating: "x", count: 200), [:])
        #expect(mcp?.summary.count == 120)
        #expect(mcp?.summary.hasSuffix("…") == true)
        #expect(mcp?.tool.count == 60)
    }

    @Test func onlyAWholeSummaryOfAReviewableToolCanBeAllowedFromIt() {
        func p(_ tool: String, _ complete: Bool) -> PendingPermission {
            PendingPermission(id: "x", tool: tool, summary: "s", createdAt: 0, expiresAt: 1, complete: complete)
        }
        for tool in ["Bash", "Write", "Edit", "MultiEdit", "NotebookEdit"] {
            #expect(p(tool, true).canAllowFromSummary)
            #expect(!p(tool, false).canAllowFromSummary)
        }
        #expect(!p("WebFetch", true).canAllowFromSummary)
    }

    @Test func allowAnswersWithTheExactJSONAndResumesWork() {
        var s = store()
        s.noteAPIActivity()
        _ = s.handle(bash("npm test"))
        let seq = s.seq
        let body = s.answerPermission(id: "p1", behavior: .allow)
        #expect(body.map { String(decoding: $0, as: UTF8.self) }
            == #"{"hookSpecificOutput":{"hookEventName":"PermissionRequest","decision":{"behavior":"allow"}}}"#)
        #expect(s.seq == seq + 1)
        #expect(s.state().sessions[0].pending == nil)
        #expect(s.state().sessions[0].status == .working)
    }

    @Test func denyAnswersWithTheExactJSON() {
        var s = store()
        s.noteAPIActivity()
        _ = s.handle(bash("npm test"))
        let body = s.answerPermission(id: "p1", behavior: .deny)
        #expect(body.map { String(decoding: $0, as: UTF8.self) }
            == #"{"hookSpecificOutput":{"hookEventName":"PermissionRequest","decision":{"behavior":"deny","message":"Denegado desde el reloj"}}}"#)
        #expect(s.state().sessions[0].pending == nil)
    }

    @Test func denyFromTheMacCarriesItsOwnMessage() {
        var s = store()
        s.noteAPIActivity()
        _ = s.handle(bash("npm test"))
        let body = s.answerPermission(id: "p1", behavior: .deny, denyMessage: "Denegado \"desde\" el Mac")!
        let o = try! JSONSerialization.jsonObject(with: body) as! [String: Any]
        let d = (o["hookSpecificOutput"] as! [String: Any])["decision"] as! [String: Any]
        #expect(d["message"] as? String == "Denegado \"desde\" el Mac")
    }

    @Test func unknownAndAnsweredIdsAreNotFound() {
        var s = store()
        s.noteAPIActivity()
        #expect(s.answerPermission(id: "p9", behavior: .allow) == nil)
        _ = s.handle(bash("npm test"))
        #expect(s.answerPermission(id: "p1", behavior: .allow) != nil)
        #expect(s.answerPermission(id: "p1", behavior: .allow) == nil)
    }

    @Test func expiryClearsThePendingAndNeverAllows() {
        var s = store()
        s.noteAPIActivity()
        _ = s.handle(bash("npm test"))
        clock.advance(59)
        #expect(s.expirePermissions().isEmpty)
        clock.advance(1)
        let seq = s.seq
        #expect(s.expirePermissions() == ["p1"])
        #expect(s.seq == seq + 1)
        #expect(s.state().sessions[0].pending == nil)
        #expect(s.state().sessions[0].status == .waiting)
        #expect(s.nextExpiry == nil)
        #expect(s.answerPermission(id: "p1", behavior: .allow) == nil)
    }

    // A late answer finds nothing and changes nothing; the sweep that follows names the request,
    // so its held hook is released.
    @Test func anExpiredRequestCannotBeAnsweredEvenBeforeTheSweep() {
        var s = store()
        s.noteAPIActivity()
        _ = s.handle(bash("npm test"))
        clock.advance(60)
        let seq = s.seq
        #expect(s.answerPermission(id: "p1", behavior: .allow) == nil)
        #expect(s.answerPermission(id: "p1", behavior: .deny) == nil)
        #expect(s.seq == seq)
        #expect(s.expirePermissions() == ["p1"])
        #expect(s.state().sessions[0].pending == nil)
        #expect(s.state().sessions[0].status == .waiting)
    }

    @Test func aClosedHookConnectionCancelsThePending() {
        var s = store()
        s.noteAPIActivity()
        _ = s.handle(bash("npm test"))
        let seq = s.seq
        s.cancelPermission(id: "p1")
        #expect(s.seq == seq + 1)
        #expect(s.state().sessions[0].pending == nil)
        // It was answered on the Mac (or Claude Code is quitting, and SessionEnd follows): nothing waits.
        #expect(s.state().sessions[0].status == .working)
        #expect(s.answerPermission(id: "p1", behavior: .allow) == nil)
        s.cancelPermission(id: "p1")
        #expect(s.seq == seq + 1)
    }

    @Test func aSecondRequestReleasesTheFirst() {
        var s = store()
        s.noteAPIActivity()
        _ = s.handle(bash("one"))
        let r = s.handle(bash("two"))
        #expect(r.outcome == .hold(id: "p2"))
        #expect(r.released == ["p1"])
        #expect(s.state().sessions[0].pending?.summary == "two")
    }

    @Test func aToolStartingKeepsTheSessionWaitingWhileARequestIsPending() {
        var s = store()
        s.noteAPIActivity()
        _ = s.handle(bash("one"))
        _ = s.handle(event("PreToolUse", "s1", ["tool_name": "Read"]))
        #expect(s.state().sessions[0].status == .waiting)
        #expect(s.state().sessions[0].pending != nil)
    }

    // MARK: ordering and pruning

    @Test func sessionsSortWaitingThenWorkingThenNewest() {
        var s = store()
        _ = s.handle(event("SessionStart", "idle-old"))
        clock.advance(1)
        _ = s.handle(event("UserPromptSubmit", "working-old", ["prompt": "x"]))
        clock.advance(1)
        _ = s.handle(event("Notification", "waiting", ["notification_type": "permission_prompt", "message": "m"]))
        clock.advance(1)
        _ = s.handle(event("SessionEnd", "ended"))
        clock.advance(1)
        _ = s.handle(event("UserPromptSubmit", "working-new", ["prompt": "x"]))
        clock.advance(1)
        _ = s.handle(event("SessionStart", "idle-new"))
        #expect(s.state().sessions.map(\.id) == ["waiting", "working-new", "working-old", "idle-new", "ended", "idle-old"])
    }

    @Test func endedSessionsAreDroppedAfterTwelveHours() {
        var s = store()
        _ = s.handle(event("SessionEnd", "gone"))
        _ = s.handle(event("SessionStart", "kept"))
        clock.advance(12 * 3600)
        #expect(s.state().sessions.count == 2)
        clock.advance(1)
        let seq = s.seq
        let st = s.state()
        #expect(st.sessions.map(\.id) == ["kept"])
        #expect(st.seq == seq + 1)
        #expect(s.state().seq == seq + 1)
    }

    @Test func atMostTwentySessionsAreReturned() {
        var s = store()
        for i in 0..<30 {
            _ = s.handle(event("SessionStart", "s\(i)"))
            clock.advance(1)
        }
        let ids = s.state().sessions.map(\.id)
        #expect(ids.count == 20)
        #expect(ids.first == "s29")
    }

    // MARK: JSON shape

    @Test func stateJSONMatchesTheProtocol() throws {
        var s = store()
        _ = s.handle(event("UserPromptSubmit", "a", ["prompt": "hola"]))
        s.noteAPIActivity()
        _ = s.handle(bash("npm test", "b"))
        let o = try JSONSerialization.jsonObject(with: s.state().json()) as! [String: Any]
        #expect(Set(o.keys) == ["seq", "serverTime", "sessions"])
        #expect(o["seq"] as? Int == 2)
        #expect(o["serverTime"] as? Int == 1_797_000_000)
        let sessions = o["sessions"] as! [[String: Any]]
        let b = sessions[0], a = sessions[1]
        let keys: Set<String> = ["id", "title", "project", "status", "activity", "lastMessage", "updatedAt", "pending"]
        #expect(Set(a.keys) == keys)
        #expect(Set(b.keys) == keys)
        #expect(a["activity"] is NSNull)
        #expect(a["pending"] is NSNull)
        #expect(a["status"] as? String == "working")
        #expect(b["status"] as? String == "waiting")
        let p = b["pending"] as! [String: Any]
        #expect(Set(p.keys) == ["id", "tool", "summary", "createdAt", "expiresAt", "complete"])
        #expect(p["complete"] as? NSNumber === kCFBooleanTrue)
        #expect(p["expiresAt"] as? Int == 1_797_000_060)
    }

    // MARK: prompts

    @Test func promptRunsOnlyForIdleSessions() {
        var s = store()
        #expect(s.beginPrompt(sessionID: "nope", text: "hola") == .unknownSession)
        _ = s.handle(event("SessionStart"))
        #expect(s.beginPrompt(sessionID: "s1", text: "") == .badRequest)
        #expect(s.beginPrompt(sessionID: "s1", text: String(repeating: "a", count: 2001)) == .badRequest)
        let seq = s.seq
        #expect(s.beginPrompt(sessionID: "s1", text: String(repeating: "a", count: 2000)) == .run(cwd: "/Users/me/code/sinsin"))
        #expect(s.seq == seq + 1)
        #expect(s.state().sessions[0].status == .working)
        #expect(s.beginPrompt(sessionID: "s1", text: "otra") == .notIdle)
    }

    @Test func promptIsRefusedForEndedAndWaitingSessions() {
        var s = store()
        _ = s.handle(event("SessionEnd", "e"))
        _ = s.handle(event("Notification", "w", ["notification_type": "permission_prompt", "message": "m"]))
        #expect(s.beginPrompt(sessionID: "e", text: "x") == .notIdle)
        #expect(s.beginPrompt(sessionID: "w", text: "x") == .notIdle)
    }

    @Test func aSessionIdThatCouldBeReadAsAnOptionIsRefused() {
        var s = store()
        _ = s.handle(event("SessionStart", "--dangerously-skip-permissions"))
        #expect(s.beginPrompt(sessionID: "--dangerously-skip-permissions", text: "x") == .badRequest)
    }

    // The resumed run ends with SessionEnd, but the session itself is still there to talk to.
    @Test func theEndOfABridgeRunLeavesTheSessionIdle() {
        var s = store()
        _ = s.handle(event("SessionStart"))
        _ = s.beginPrompt(sessionID: "s1", text: "sigue")
        _ = s.handle(event("UserPromptSubmit", "s1", ["prompt": "sigue"]))
        _ = s.handle(event("Stop", "s1", ["last_assistant_message": "hecho"]))
        _ = s.handle(event("SessionEnd"))
        #expect(s.state().sessions[0].status == .idle)
        _ = s.promptFinished(sessionID: "s1")
        #expect(s.state().sessions[0].status == .idle)
        _ = s.handle(event("SessionEnd"))
        #expect(s.state().sessions[0].status == .ended)
    }

    @Test func aRunThatDiesLeavesTheSessionIdle() {
        var s = store()
        _ = s.handle(event("SessionStart"))
        _ = s.beginPrompt(sessionID: "s1", text: "sigue")
        s.noteAPIActivity()
        _ = s.handle(bash("ls"))
        #expect(s.promptFinished(sessionID: "s1") == ["p1"])
        let x = s.state().sessions[0]
        #expect(x.status == .idle)
        #expect(x.pending == nil)
    }
}
