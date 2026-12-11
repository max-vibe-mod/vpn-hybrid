import XCTest
@testable import VPNHybrid

final class ConfigBuilderTests: XCTestCase {
    func testBuildIncludesSniffDnsAndQuicReject() throws {
        let node = Node(
            tag: "a-0",
            name: "Test VLESS",
            protocolName: "vless",
            server: "example.com",
            port: 443,
            kind: "outbound",
            body: #"{"type":"vless","server":"example.com","server_port":443,"uuid":"00000000-0000-0000-0000-000000000001"}"#
        )
        let json = try ConfigBuilder.build(
            nodes: [node],
            selectedTag: "auto",
            smoothHandover: true,
            bypassLan: true,
            bootstrapDns: "8.8.8.8",
            sniffEnabled: true,
            remoteDns: true,
            blockQuic: true
        )
        XCTAssertTrue(json.contains(#""action":"sniff"#) || json.contains("\"action\":\"sniff\""))
        XCTAssertTrue(json.contains("hijack-dns"))
        XCTAssertTrue(json.contains("quic"))
        XCTAssertTrue(json.contains("fakeip"))
        XCTAssertTrue(json.contains("172.19.0.1/30"))
        XCTAssertFalse(json.contains("strict_route"))
        XCTAssertFalse(json.contains("exclude_package"))
    }

    func testEmptyNodesThrows() {
        XCTAssertThrowsError(
            try ConfigBuilder.build(
                nodes: [],
                selectedTag: "auto",
                smoothHandover: true,
                bypassLan: true,
                bootstrapDns: "8.8.8.8"
            )
        )
    }

    func testNodePolicyPrefersNonLTE() {
        let nodes = [
            Node(tag: "1", name: "LTE White", protocolName: "vless", server: "a.com", port: 443, kind: "outbound", body: "{}"),
            Node(tag: "2", name: "NL Reality", protocolName: "vless", server: "b.com", port: 443, kind: "outbound", body: "{}"),
        ]
        let pool = NodePolicy.pool(nodes: nodes, selectedTag: "auto")
        XCTAssertEqual(pool.first?.tag, "2")
    }

    func testSpeedRankLastGoodFirst() {
        let nodes = [
            Node(tag: "a", name: "A", protocolName: "vless", server: "a.com", port: 443, kind: "outbound", body: "{}"),
            Node(tag: "b", name: "B", protocolName: "vless", server: "b.com", port: 443, kind: "outbound", body: "{}"),
        ]
        let ordered = SpeedRank.order(nodes, speeds: [:], delays: [:], lastGood: "b")
        XCTAssertEqual(ordered.first?.tag, "b")
    }
}
