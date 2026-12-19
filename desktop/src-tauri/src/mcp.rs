//! Built-in Model Context Protocol (MCP) JSON-RPC 2.0 endpoint served over `/mcp` and `humming mcp` stdio.

use serde_json::{json, Value};

pub const PROTOCOL_VERSION: &str = "2024-11-05";

fn tool(name: &str, desc: &str, props: Value, req: &[&str]) -> Value {
    let schema = if req.is_empty() { json!({ "type": "object", "properties": props }) }
        else { json!({ "type": "object", "properties": props, "required": req }) };
    json!({ "name": name, "description": desc, "inputSchema": schema })
}

pub fn tools_schema() -> Value {
    json!([
        tool("humming_list_meetings", "List saved offline meetings (id, title, started_ms, segment count, whether summary exists).", json!({ "limit": { "type": "integer", "minimum": 1, "maximum": 100 } }), &[]),
        tool("humming_get_meeting", "Get full Markdown notes, synthesized summary, and timestamped speaker transcript for one meeting by id.", json!({ "id": { "type": "integer" } }), &["id"]),
        tool("humming_search_meetings", "Search notes and timestamped transcripts across all saved offline meetings.", json!({ "query": { "type": "string" }, "max_hits": { "type": "integer", "minimum": 1, "maximum": 50 } }), &["query"]),
        tool("humming_list_history", "List recent local voice dictations (filtered optionally by substring query).", json!({ "limit": { "type": "integer", "minimum": 1, "maximum": 100 }, "query": { "type": "string" } }), &[]),
        tool("humming_cleanup_text", "Clean raw dictated text with Humming's offline filler, self-correction, list, and per-app dictionary rules.", json!({ "text": { "type": "string" }, "app": { "type": "string" }, "clipboard": { "type": "string" } }), &["text"]),
        tool("humming_process_text", "Process text through Humming's full offline cleanup pipeline with explicit app profile and filler options.", json!({ "text": { "type": "string" }, "app": { "type": "string" }, "profile": { "type": "string" }, "remove_fillers": { "type": "boolean" }, "spoken_numbers": { "type": "boolean" } }), &["text"]),
        tool("humming_transliterate_bangla", "Transliterate romanized Avro phonetic text into Bangla Unicode script.", json!({ "text": { "type": "string" } }), &["text"]),
        tool("humming_autocorrect", "Suggest fuzzy Damerau-Levenshtein spelling corrections from Humming's developer and personal dictionary.", json!({ "word": { "type": "string" }, "max_dist": { "type": "integer", "minimum": 1, "maximum": 3 }, "limit": { "type": "integer", "minimum": 1, "maximum": 20 } }), &["word"]),
        tool("humming_catchup_meeting", "Generate an offline catch-up digest over the most recent minutes of a meeting (decisions, open questions, action items, speaker breakdown).", json!({ "id": { "type": "integer" }, "window_minutes": { "type": "integer", "minimum": 0, "maximum": 240 } }), &["id"]),
        tool("humming_get_status", "Get Humming desktop status, version, active speech model, execution provider, downloaded models, and dictation usage stats.", json!({}), &[]),
        tool("humming_transcribe_file", "Transcribe a local WAV audio file offline using Humming's loaded Parakeet/Moonshine engine, with optional dictation cleanup.", json!({ "wav_path": { "type": "string" }, "clean": { "type": "boolean" }, "app": { "type": "string" } }), &["wav_path"]),
    ])
}

fn ok_resp(id: Value, result: Value) -> (u16, Value) { (200, json!({ "jsonrpc": "2.0", "id": id, "result": result })) }
fn err_resp(status: u16, id: Value, code: i64, msg: impl Into<String>) -> (u16, Value) {
    (status, json!({ "jsonrpc": "2.0", "id": id, "error": { "code": code, "message": msg.into() } }))
}

pub fn dispatch<F>(raw_body: &[u8], mut exec: F) -> (u16, Value)
where
    F: FnMut(&str, &Value) -> Result<String, String>,
{
    let req: Value = match serde_json::from_slice(raw_body) { Ok(v) => v, Err(e) => return err_resp(400, Value::Null, -32700, format!("Parse error: {e}")) };
    let id = req.get("id").cloned().unwrap_or(Value::Null);
    let Some(method) = req.get("method").and_then(|m| m.as_str()) else { return err_resp(400, id, -32600, "Invalid Request: missing method"); };
    let params = req.get("params").cloned().unwrap_or_else(|| json!({}));
    match method {
        "initialize" => ok_resp(id, json!({ "protocolVersion": PROTOCOL_VERSION, "capabilities": { "tools": { "listChanged": false } }, "serverInfo": { "name": "humming", "version": env!("CARGO_PKG_VERSION") } })),
        m if m.starts_with("notifications/") => (202, json!({})),
        "ping" => ok_resp(id, json!({})),
        "tools/list" => ok_resp(id, json!({ "tools": tools_schema() })),
        "tools/call" => {
            let Some(name) = params.get("name").and_then(|n| n.as_str()) else { return err_resp(400, id, -32602, "Invalid params: missing tool name"); };
            let args = params.get("arguments").cloned().unwrap_or_else(|| json!({}));
            match exec(name, &args) {
                Ok(text) => ok_resp(id, json!({ "content": [{ "type": "text", "text": text }], "isError": false })),
                Err(msg) => ok_resp(id, json!({ "content": [{ "type": "text", "text": msg }], "isError": true })),
            }
        }
        other => err_resp(200, id, -32601, format!("Method not found: {other}")),
    }
}

pub fn run_stdio_io<R: std::io::BufRead, W: std::io::Write, F>(reader: R, mut writer: W, mut exec: F) -> std::io::Result<()>
where
    F: FnMut(&str, &Value) -> Result<String, String>,
{
    for line in reader.lines() {
        let line = line?;
        let trimmed = line.trim();
        if trimmed.is_empty() { continue; }
        let (status, payload) = dispatch(trimmed.as_bytes(), &mut exec);
        if status == 202 { continue; }
        writer.write_all(serde_json::to_string(&payload).unwrap_or_else(|_| "{}".into()).as_bytes())?;
        writer.write_all(b"\n")?;
        writer.flush()?;
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test] fn initializes_lists_and_calls_tools() {
        let (st, init) = dispatch(br#"{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}"#, |_, _| unreachable!());
        assert_eq!((st, init["result"]["protocolVersion"].as_str(), init["result"]["serverInfo"]["name"].as_str()), (200, Some(PROTOCOL_VERSION), Some("humming")));
        assert_eq!(dispatch(br#"{"jsonrpc":"2.0","method":"notifications/initialized"}"#, |_, _| unreachable!()).0, 202);
        let (st_p, ping) = dispatch(br#"{"jsonrpc":"2.0","id":2,"method":"ping"}"#, |_, _| unreachable!());
        assert_eq!((st_p, ping["id"].as_i64()), (200, Some(2)));
        let (st_l, list) = dispatch(br#"{"jsonrpc":"2.0","id":3,"method":"tools/list"}"#, |_, _| unreachable!());
        let tools = list["result"]["tools"].as_array().unwrap();
        let names: Vec<&str> = tools.iter().filter_map(|t| t["name"].as_str()).collect();
        assert_eq!((st_l, tools.len()), (200, 11));
        for exp in ["humming_list_meetings", "humming_get_meeting", "humming_search_meetings", "humming_list_history", "humming_cleanup_text", "humming_process_text", "humming_transliterate_bangla", "humming_autocorrect", "humming_catchup_meeting", "humming_get_status", "humming_transcribe_file"] {
            assert!(names.contains(&exp), "missing MCP tool {exp}");
        }
        let (st_c, call) = dispatch(br#"{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"humming_search_meetings","arguments":{"query":"Android"}}}"#, |n, a| Ok(format!("{n}:{}", a["query"].as_str().unwrap_or(""))));
        assert_eq!((st_c, call["result"]["isError"].as_bool(), call["result"]["content"][0]["text"].as_str()), (200, Some(false), Some("humming_search_meetings:Android")));
        let (_, err_call) = dispatch(br#"{"jsonrpc":"2.0","id":5,"method":"tools/call","params":{"name":"unknown"}}"#, |n, _| Err(format!("unknown tool {n}")));
        assert_eq!(err_call["result"]["isError"], true);
        assert!(err_call["result"]["content"][0]["text"].as_str().unwrap().contains("unknown tool"));
    }

    #[test] fn handles_parse_and_method_errors() {
        let (st_p, p) = dispatch(b"{not-json", |_, _| Ok(String::new()));
        let (st_m, m) = dispatch(br#"{"jsonrpc":"2.0","id":9,"method":"bogus"}"#, |_, _| Ok(String::new()));
        let (st_r, r) = dispatch(br#"{"jsonrpc":"2.0","id":10,"method":"tools/call","params":{}}"#, |_, _| Ok(String::new()));
        assert_eq!((st_p, p["error"]["code"].as_i64(), st_m, m["error"]["code"].as_i64(), st_r, r["error"]["code"].as_i64()), (400, Some(-32700), 200, Some(-32601), 400, Some(-32602)));
    }

    #[test] fn stdio_transport_handles_initialize_notification_list_and_call() {
        let input = concat!(
            "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{}}\n",
            "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}\n\n",
            "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}\n",
            "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\",\"params\":{\"name\":\"humming_get_status\",\"arguments\":{}}}\n"
        );
        let mut out = Vec::new();
        run_stdio_io(std::io::Cursor::new(input.as_bytes()), &mut out, |name, _| Ok(format!("ok:{name}"))).unwrap();
        let text = String::from_utf8(out).unwrap();
        let lines: Vec<&str> = text.lines().collect();
        assert_eq!(lines.len(), 3, "notification must not emit output: {text}");
        assert_eq!(serde_json::from_str::<Value>(lines[0]).unwrap()["result"]["protocolVersion"], PROTOCOL_VERSION);
        assert_eq!(serde_json::from_str::<Value>(lines[1]).unwrap()["result"]["tools"].as_array().unwrap().len(), 11);
        let r3: Value = serde_json::from_str(lines[2]).unwrap();
        assert_eq!((r3["id"].as_i64(), r3["result"]["isError"].as_bool(), r3["result"]["content"][0]["text"].as_str()), (Some(3), Some(false), Some("ok:humming_get_status")));
    }
}
