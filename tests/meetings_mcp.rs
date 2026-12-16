//! `hex mcp` speaks MCP over stdio against synthetic fixture meetings.
#![cfg(target_os = "macos")]

use std::io::{BufRead, BufReader, Read, Write};
use std::net::{TcpListener, TcpStream};
use std::path::Path;
use std::process::{Command, Stdio};
use std::sync::mpsc;
use std::time::Duration;

use serde_json::{Value, json};

#[test]
fn mcp_server_initializes_lists_tools_and_answers_calls_over_stdio() {
    let fixtures = Path::new(env!("CARGO_MANIFEST_DIR")).join("tests/fixtures/meetings");
    let support = std::env::temp_dir().join(format!("hex-mcp-support-{}", std::process::id()));
    let mut child = Command::new(env!("CARGO_BIN_EXE_hex"))
        .arg("mcp")
        .arg("--meetings-dir")
        .arg(&fixtures)
        .env("HEX_APPLICATION_SUPPORT_DIR", &support)
        .stdin(Stdio::piped())
        .stdout(Stdio::piped())
        .stderr(Stdio::inherit())
        .spawn()
        .unwrap();
    let mut stdin = child.stdin.take().unwrap();
    let stdout = child.stdout.take().unwrap();
    let (sender, receiver) = mpsc::channel();
    std::thread::spawn(move || {
        for line in BufReader::new(stdout).lines() {
            let Ok(line) = line else { break };
            if sender.send(line).is_err() {
                break;
            }
        }
    });
    let mut send = move |message: Value| {
        writeln!(stdin, "{message}").unwrap();
        stdin.flush().unwrap();
    };
    let receive = |id: u64| -> Value {
        let timeout = Duration::from_secs(if id == 1 { 60 } else { 20 });
        loop {
            let line = receiver
                .recv_timeout(timeout)
                .unwrap_or_else(|error| panic!("MCP response to request {id}: {error}"));
            let message: Value = serde_json::from_str(&line)
                .unwrap_or_else(|error| panic!("stdout must carry only JSON-RPC: {error}: {line}"));
            if message["id"] == json!(id) {
                return message;
            }
        }
    };

    send(
        json!({"jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {
            "protocolVersion": "2025-06-18",
            "capabilities": {},
            "clientInfo": {"name": "hex-test", "version": "1"}
        }}),
    );
    let initialized = receive(1);
    assert_eq!(initialized["result"]["serverInfo"]["name"], "hex");
    let instructions = initialized["result"]["instructions"].as_str().unwrap();
    assert!(instructions.contains("set_rewrite_provider"));
    assert!(instructions.contains("Meeting tools and resources are read-only"));
    assert!(initialized["result"]["capabilities"]["tools"].is_object());
    send(json!({"jsonrpc": "2.0", "method": "notifications/initialized"}));

    send(json!({"jsonrpc": "2.0", "id": 2, "method": "tools/list"}));
    let tools = receive(2);
    let tools = tools["result"]["tools"].as_array().unwrap();
    let mut names = tools
        .iter()
        .map(|tool| tool["name"].as_str().unwrap())
        .collect::<Vec<_>>();
    names.sort_unstable();
    assert_eq!(
        names,
        [
            "get_chapters",
            "get_meeting_notes",
            "get_transcript",
            "list_meetings",
            "list_rewrite_models",
            "rewrite_status",
            "search_transcripts",
            "set_rewrite_model",
            "set_rewrite_provider",
        ]
    );
    for tool in tools {
        let writes = tool["name"].as_str().unwrap().starts_with("set_rewrite_");
        assert_eq!(tool["annotations"]["readOnlyHint"], !writes, "{tool}");
        assert_eq!(tool["inputSchema"]["type"], "object", "{tool}");
        if writes {
            assert_eq!(tool["annotations"]["destructiveHint"], false, "{tool}");
            assert_eq!(tool["annotations"]["openWorldHint"], false, "{tool}");
        }
        if tool["name"] == "list_rewrite_models" {
            assert!(
                tool["inputSchema"]["properties"].get("base_url").is_none(),
                "{tool}"
            );
        }
    }
    let search = tools
        .iter()
        .find(|tool| tool["name"] == "search_transcripts")
        .unwrap();
    assert_eq!(search["inputSchema"]["required"], json!(["query"]));
    let transcript = tools
        .iter()
        .find(|tool| tool["name"] == "get_transcript")
        .unwrap();
    for bound in ["start", "end", "from", "to"] {
        assert!(
            transcript["inputSchema"]["properties"][bound].is_object(),
            "{transcript}"
        );
    }

    send(
        json!({"jsonrpc": "2.0", "id": 3, "method": "tools/call", "params": {
            "name": "search_transcripts",
            "arguments": {"query": "Dax", "limit": 3}
        }}),
    );
    let result = receive(3);
    let text = result["result"]["content"][0]["text"].as_str().unwrap();
    assert!(text.contains("1790000000000-1001"), "{text}");
    assert!(text.contains("**Dax**"), "{text}");

    send(
        json!({"jsonrpc": "2.0", "id": 4, "method": "tools/call", "params": {
            "name": "get_transcript",
            "arguments": {"meeting_id": "1790000000000-1001", "start": 20, "end": "0:30"}
        }}),
    );
    let result = receive(4);
    let text = result["result"]["content"][0]["text"].as_str().unwrap();
    assert!(text.contains("Showing 00:16–00:31"), "{text}");

    send(
        json!({"jsonrpc": "2.0", "id": 41, "method": "tools/call", "params": {
            "name": "get_transcript",
            "arguments": {
                "meeting_id": "1790000000000-1001", "start": null, "end": null,
                "from": "0:20", "to": 30
            }
        }}),
    );
    let result = receive(41);
    let text = result["result"]["content"][0]["text"].as_str().unwrap();
    assert!(text.contains("Showing 00:16–00:31"), "{text}");
    assert!(!text.contains("write the spec"), "{text}");

    for (id, arguments, error) in [
        (
            42,
            json!({"meeting_id": "1790000000000-1001", "from": "0:30", "to": "0:20"}),
            "The range start 00:30 must be earlier than its end 00:20.",
        ),
        (
            43,
            json!({"meeting_id": "1790000000000-1001", "start": "5:00"}),
            "The range starts at 05:00, after the meeting's end at 00:40.",
        ),
        (
            44,
            json!({"meeting_id": "1790000000000-1001", "to": 0}),
            "The range start 00:00 must be earlier than its end 00:00.",
        ),
        (
            45,
            json!({"meeting_id": "1790000000000-1001", "start": "0:10", "from": "0:20"}),
            "Give either start or from, not both.",
        ),
    ] {
        send(
            json!({"jsonrpc": "2.0", "id": id, "method": "tools/call", "params": {
                "name": "get_transcript", "arguments": arguments
            }}),
        );
        let result = receive(id);
        assert_eq!(result["result"]["isError"], true, "{result}");
        let text = result["result"]["content"][0]["text"].as_str().unwrap();
        assert_eq!(text, error);
    }

    send(
        json!({"jsonrpc": "2.0", "id": 5, "method": "tools/call", "params": {
            "name": "get_meeting_notes",
            "arguments": {"meeting_id": "missing"}
        }}),
    );
    let result = receive(5);
    assert_eq!(result["result"]["isError"], true, "{result}");

    send(
        json!({"jsonrpc": "2.0", "id": 51, "method": "tools/call", "params": {
            "name": "get_chapters",
            "arguments": {"meeting_id": "1790000000000-1001"}
        }}),
    );
    let result = receive(51);
    let text = result["result"]["content"][0]["text"].as_str().unwrap();
    assert!(
        text.contains("No chapters are stored for this meeting."),
        "{text}"
    );

    send(
        json!({"jsonrpc": "2.0", "id": 6, "method": "resources/read", "params": {
            "uri": "hex-meeting://1790000000000-1001"
        }}),
    );
    let result = receive(6);
    let markdown = result["result"]["contents"][0]["text"].as_str().unwrap();
    assert!(markdown.starts_with("# Weekly sync"), "{result}");

    let mut call_tool = |id, name, arguments| {
        send(
            json!({"jsonrpc": "2.0", "id": id, "method": "tools/call", "params": {
                "name": name, "arguments": arguments
            }}),
        );
        receive(id)["result"].clone()
    };
    for (id, name, arguments) in [
        (60, "set_rewrite_provider", json!({"provider": "local"})),
        (
            61,
            "set_rewrite_model",
            json!({"model": "qwen3:4b", "mode": "Work"}),
        ),
    ] {
        let reply = call_tool(id, name, arguments);
        assert_eq!(reply["isError"], true, "{reply}");
        assert!(
            reply["content"][0]["text"]
                .as_str()
                .unwrap()
                .contains("Hex is not running")
        );
    }
    assert!(
        !support.exists(),
        "hex mcp must not create Application Support state"
    );

    std::fs::create_dir(&support).unwrap();
    let ollama = TcpListener::bind("127.0.0.1:0").unwrap();
    let base_url = format!("http://{}", ollama.local_addr().unwrap());
    let saved = json!({
        "dictation_processing": {"rewrite": {"provider": "local", "local_base_url": base_url}},
        "labs": {"local_rewrite": true},
    });
    let file = support.join("settings.json");
    std::fs::write(&file, saved.to_string()).unwrap();
    let ollama = std::thread::spawn(move || {
        for catalog in [
            json!({"models": [{"name": "qwen3:4b"}]}),
            json!({"models": [{"name": "qwen3:4b"}]}),
            json!({"models": "server-controlled failure details"}),
            json!({"models": "server-controlled failure details"}),
        ] {
            let (mut stream, _) = ollama.accept().unwrap();
            let (headers, _) = read_request(&mut stream);
            assert!(
                headers.starts_with("GET /api/tags HTTP/1.1\r\n"),
                "{headers}"
            );
            respond(&mut stream, catalog);
        }
    });
    let result_json = |reply: Value| -> Value {
        assert_ne!(reply["isError"], true, "{reply}");
        serde_json::from_str(reply["content"][0]["text"].as_str().unwrap()).unwrap()
    };
    let reply = result_json(call_tool(62, "rewrite_status", json!({})));
    assert_eq!(reply["provider"], "local");
    assert_eq!(reply["lab_enabled"], true);
    assert_eq!(reply["ollama_available"], true);
    let reply = result_json(call_tool(63, "list_rewrite_models", json!({})));
    assert_eq!(reply, json!({"base_url": base_url, "models": ["qwen3:4b"]}));
    let status = result_json(call_tool(70, "rewrite_status", json!({})));
    assert_eq!(status["ollama_available"], false);
    assert_eq!(status["ollama_error"], "Ollama is unavailable");
    let reply = call_tool(71, "list_rewrite_models", json!({}));
    assert_eq!(reply["isError"], true, "{reply}");
    assert_eq!(reply["content"][0]["text"], "Ollama is unavailable");
    ollama.join().unwrap();

    let control = TcpListener::bind("127.0.0.1:0").unwrap();
    let token = format!("hex_{}", "a".repeat(64));
    std::fs::write(
        support.join("local-api.json"),
        json!({
            "port": control.local_addr().unwrap().port(),
            "token": token,
            "apiVersion": "2",
            "pid": std::process::id(),
        })
        .to_string(),
    )
    .unwrap();
    let changed_url = "http://localhost:3000/ollama";
    let requests = [
        json!({"command": "settings-apply", "values": {
            "dictation_processing.rewrite.provider": "local",
            "dictation_processing.rewrite.local_base_url": changed_url
        }}),
        json!({"command": "settings-set", "key": "dictation_processing.rewrite.local_default_model",
            "value": "qwen3:4b"}),
        json!({"command": "rewrite-set-mode-model", "mode": "Work", "model": "qwen3:4b"}),
    ];
    let server = std::thread::spawn(move || {
        for expected in requests {
            loop {
                let (mut stream, _) = control.accept().unwrap();
                let (headers, body) = read_request(&mut stream);
                if headers.is_empty() {
                    // Discovery checks that the port is live before sending /control.
                    continue;
                }
                assert!(
                    headers.starts_with("POST /control HTTP/1.1\r\n"),
                    "{headers}"
                );
                assert!(
                    headers
                        .to_ascii_lowercase()
                        .contains(&format!("authorization: bearer {token}"))
                );
                let mut request: Value = serde_json::from_slice(&body).unwrap();
                let version = request.as_object_mut().unwrap().remove("version").unwrap();
                assert!(version.is_u64());
                assert_eq!(request, expected);
                respond(
                    &mut stream,
                    json!({
                        "version": version, "status": "done", "changed": true, "message": "Saved"
                    }),
                );
                break;
            }
        }
    });
    for (id, name, arguments) in [
        (
            64,
            "set_rewrite_provider",
            json!({"provider": "local", "base_url": changed_url}),
        ),
        (65, "set_rewrite_model", json!({"model": "qwen3:4b"})),
        (
            66,
            "set_rewrite_model",
            json!({"model": "qwen3:4b", "mode": "Work"}),
        ),
    ] {
        assert_eq!(result_json(call_tool(id, name, arguments))["changed"], true);
    }
    server.join().unwrap();

    drop(send);
    let status = child.wait().unwrap();
    assert!(status.success(), "{status}");
    assert_eq!(std::fs::read_to_string(file).unwrap(), saved.to_string());
    std::fs::remove_dir_all(support).unwrap();
}

fn read_request(stream: &mut TcpStream) -> (String, Vec<u8>) {
    stream
        .set_read_timeout(Some(Duration::from_secs(5)))
        .unwrap();
    let mut reader = BufReader::new(stream);
    let mut headers = String::new();
    loop {
        let mut line = String::new();
        if reader.read_line(&mut line).unwrap() == 0 || line == "\r\n" {
            break;
        }
        headers.push_str(&line);
    }
    let length = headers
        .lines()
        .find_map(|line| {
            let (key, value) = line.split_once(':')?;
            key.eq_ignore_ascii_case("content-length")
                .then(|| value.trim().parse().unwrap())
        })
        .unwrap_or(0);
    let mut body = vec![0; length];
    reader.read_exact(&mut body).unwrap();
    (headers, body)
}

fn respond(stream: &mut TcpStream, body: Value) {
    let body = body.to_string();
    write!(stream, "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}", body.len()).unwrap();
}
