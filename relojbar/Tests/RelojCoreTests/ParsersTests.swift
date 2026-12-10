import Foundation
import Testing
@testable import RelojCore

@Suite struct ParsersTests {
    @Test func devicesParsesSerialsAndStates() {
        let out = """
        * daemon not running; starting now at tcp:5037
        * daemon started successfully
        List of devices attached
        192.168.0.50:5555\tdevice
        R5CT123ABC\tunauthorized
        10.0.0.2:5555\toffline

        """
        let devices = AdbParsers.devices(out)
        #expect(devices.count == 3)
        #expect(devices[0] == AdbDevice(serial: "192.168.0.50:5555", state: "device"))
        #expect(AdbParsers.tcpSerials(devices) == ["192.168.0.50:5555"])
    }

    // Tailscale peers: online Android devices only, IPv4, watches first.
    @Test func tailscalePeersOnlineAndroidWatchFirst() {
        let json = """
        {"Peer": {
          "a": {"HostName": "Phone", "OS": "android", "Online": true, "TailscaleIPs": ["100.64.0.2", "fd7a::1"]},
          "b": {"HostName": "Galaxy Watch", "OS": "android", "Online": true, "TailscaleIPs": ["100.64.0.1", "fd7a::2"]},
          "c": {"HostName": "Old phone", "OS": "android", "Online": false, "TailscaleIPs": ["100.64.0.3"]},
          "d": {"HostName": "server", "OS": "linux", "Online": true, "TailscaleIPs": ["100.64.0.4"]}
        }}
        """
        #expect(TailscaleParsers.androidPeerIPs(Data(json.utf8)) == ["100.64.0.1", "100.64.0.2"])
    }

    @Test func tailscalePeersBadJsonIsEmpty() {
        #expect(TailscaleParsers.androidPeerIPs(Data("not json".utf8)).isEmpty)
        #expect(TailscaleParsers.androidPeerIPs(Data("{}".utf8)).isEmpty)
    }

    @Test func mdnsExtractsAdbEndpointsOnly() {
        let out = """
        List of discovered mdns services
        adb-ABC123\t_adb._tcp\t192.168.0.50:5555
        adb-ABC123-xyz\t_adb-tls-connect._tcp\t10.0.0.25:37115
        adb-ABC123-pair\t_adb-tls-pairing._tcp\t192.168.0.50:40000
        other\t_http._tcp\t192.168.1.9:80
        """
        let eps = AdbParsers.mdnsEndpoints(out)
        #expect(eps == [Endpoint(ip: "192.168.0.50", port: 5555), Endpoint(ip: "10.0.0.25", port: 37115)])
    }

    @Test func mdnsEmpty() {
        #expect(AdbParsers.mdnsEndpoints("List of discovered mdns services\n").isEmpty)
    }

    @Test func connectClassification() {
        #expect(AdbParsers.classifyConnect("connected to 192.168.0.50:5555") == .connected)
        #expect(AdbParsers.classifyConnect("already connected to 192.168.0.50:5555") == .alreadyConnected)
        #expect(AdbParsers.classifyConnect("failed to connect to '10.0.0.5:5555': No route to host") == .noRoute)
        #expect(AdbParsers.classifyConnect("failed to authenticate to 10.0.0.5:5555") == .unauthorized)
        #expect(AdbParsers.classifyConnect("failed to connect to '10.0.0.5:5555': Connection refused") == .refused)
        #expect(AdbParsers.classifyConnect("failed to connect to '10.0.0.5:5555': Connection timed out") == .timeout)
        if case .other(let s) = AdbParsers.classifyConnect("boom") { #expect(s == "boom") } else { Issue.record("expected other") }
    }

    @Test func batteryLevel() {
        let out = "Current Battery Service state:\n  AC powered: false\n  level: 87\n  scale: 100\n"
        #expect(AdbParsers.batteryLevel(out) == 87)
        #expect(AdbParsers.batteryLevel("nothing") == nil)
    }

    @Test func freeStorageFromDf() {
        let out = "Filesystem       Size  Used Avail Use% Mounted on\n/dev/block/loop2 1.2G  399M  828M  33% /data\n"
        #expect(AdbParsers.freeStorage(out) == "828M libres de 1.2G")
        #expect(AdbParsers.freeStorage("Filesystem Size Used Avail Use% Mounted on") == nil)
        #expect(AdbParsers.freeStorage("") == nil)
    }
}
