pub mod autocorrect;
pub mod bangla;
pub mod command;
pub mod ffi;
pub mod vad;

#[cfg(feature = "wasm")]
pub mod wasm;

#[cfg(test)]
mod tests {
    use crate::autocorrect::{damerau_levenshtein, AutocorrectEngine};
    use crate::bangla::{is_phonetic_input, transliterate};
    use crate::command::{classify_command, CommandIntent};
    use crate::ffi::{
        humming_autocorrect_free, humming_autocorrect_new, humming_autocorrect_suggest,
        humming_bangla_transliterate, humming_command_classify, humming_vad_speech_ranges,
        HummingVadRange,
    };
    use crate::vad::{speech_ranges, VadParams};

    #[test]
    fn bangla_phonetic_full_kotlin_parity() {
        let cases = [
            ("ami", "আমি"),
            ("tumi", "তুমি"),
            ("kemon", "কেমন"),
            ("amar", "আমার"),
            ("ek", "এক"),
            ("bhalobashi", "ভালবাশি"),
            ("bangla", "বাংলা"),
            ("bangladesh", "বাংলাদেশ"),
            ("bangali", "বাঙালি"),
            ("korte", "কর্তে"),
            ("prem", "প্রেম"),
            ("byobohar", "ব্যবহার"),
            ("swamI", "স্বামী"),
            ("biggan", "বিজ্ঞান"),
            ("kkhoma", "ক্ষমা"),
            ("kt", "ক্ত"),
            ("bgh", "ব্ঘ"),
            ("ka t", "কা ত"),
            ("kot", "কত"),
            ("byk", "ব্যক"),
            ("swk", "স্বক"),
            ("boi", "বই"),
            ("bou", "বউ"),
            ("oi", "ঐ"),
            ("bOI", "বৈ"),
            ("ai", "আই"),
            ("onek", "অনেক"),
            ("wa", "ওয়া"),
            ("Wa", "ওয়া"),
            ("wi", "ওয়ি"),
            ("we", "ওয়ে"),
            ("wI", "ওয়ী"),
            ("wOI", "ওয়ৈ"),
            ("hawa", "হাওয়া"),
            ("w", "ও"),
            ("wk", "ওক"),
            ("Taka", "টাকা"),
            ("Dal", "ডাল"),
            ("karoN", "কারণ"),
            ("Ami", "আমি"),
            ("baRi", "বাড়ি"),
            ("123", "১২৩"),
            ("ami, tumi", "আমি, তুমি"),
            ("", ""),
        ];
        for (inp, exp) in cases {
            assert_eq!(transliterate(inp), exp, "mismatch for input={inp:?}");
        }
        assert!(is_phonetic_input("ami"));
        assert!(is_phonetic_input("Taka"));
        assert!(!is_phonetic_input("a1"));
        assert!(!is_phonetic_input(""));
    }

    #[test]
    fn autocorrect_trie_and_bktree_transposition() {
        let lex = "keyboard\t950\nkeyboards\t400\nhello\t1200\nhelp\t900\nworld\t1100\nwhisper\t700\n";
        let eng = AutocorrectEngine::from_lexicon(lex);
        assert_eq!(eng.len(), 6);
        assert!(eng.contains_exact("keyboard"));
        assert!(!eng.contains_exact("keybaord"));
        assert_eq!(damerau_levenshtein("keybaord", "keyboard"), 1);

        let sugg = eng.suggest("keybaord", 2, 3);
        assert_eq!(sugg[0].word, "keyboard");
        assert_eq!(sugg[0].distance, 1);

        let pref = eng.complete_prefix("key", 5);
        assert_eq!(pref.len(), 2);
        assert_eq!(pref[0].word, "keyboard");
    }

    #[test]
    fn command_mode_intent_parser_cases() {
        assert_eq!(classify_command("um, scratch that."), CommandIntent::Undo);
        assert_eq!(classify_command("Please make it formal."), CommandIntent::Formal);
        assert_eq!(classify_command("make this shorter please"), CommandIntent::Shorter);
        assert_eq!(classify_command("bullet points"), CommandIntent::Bullets);
        assert_eq!(
            classify_command("Translate it to Spanish."),
            CommandIntent::Translate { language: "Spanish".to_string() }
        );
        assert_eq!(
            classify_command("change Tuesday to Thursday"),
            CommandIntent::Replace {
                target: "Tuesday".to_string(),
                replacement: "Thursday".to_string(),
            }
        );
        assert_eq!(
            classify_command("capitalize the word humming"),
            CommandIntent::Capitalize { target: "humming".to_string() }
        );
        assert_eq!(classify_command("change Tuesday to tuesday"), CommandIntent::None);
        assert_eq!(classify_command("normal dictated sentence without command"), CommandIntent::None);
    }

    #[test]
    fn vad_finds_speech_and_drops_short_click() {
        let mut s = vec![0.0f32; 16_000];
        for i in 0..8_000 {
            s.push(0.3 * (i as f32 * 0.2).sin());
        }
        s.extend(vec![0.0f32; 16_000]);
        let r = speech_ranges(&s, 16_000, &VadParams::default());
        assert_eq!(r.len(), 1);
        assert!(r[0].0 <= 16_000 && r[0].1 >= 24_000);

        let mut click = vec![0.0f32; 16_000];
        for i in 0..480 {
            click.push(0.5 * (i as f32 * 0.2).sin());
        }
        click.extend(vec![0.0f32; 16_000]);
        assert!(speech_ranges(&click, 16_000, &VadParams::default()).is_empty());
    }

    #[test]
    fn c_abi_roundtrip() {
        unsafe {
            let inp = b"bangladesh";
            let mut out = [0u8; 64];
            let n = humming_bangla_transliterate(inp.as_ptr(), inp.len(), out.as_mut_ptr(), out.len());
            assert_eq!(std::str::from_utf8(&out[..n]).unwrap(), "বাংলাদেশ");

            let lex = b"humming\t500\nhuman\t300\n";
            let h = humming_autocorrect_new(lex.as_ptr(), lex.len());
            assert!(!h.is_null());
            let q = b"huming";
            let sn = humming_autocorrect_suggest(h, q.as_ptr(), q.len(), 1, 2, out.as_mut_ptr(), out.len());
            assert_eq!(std::str::from_utf8(&out[..sn]).unwrap(), "humming");
            humming_autocorrect_free(h);

            let cmd = b"please make it formal";
            assert_eq!(humming_command_classify(cmd.as_ptr(), cmd.len()), 5);

            let mut pcm = vec![0.0f32; 8_000];
            for i in 0..4_800 {
                pcm.push(0.3 * (i as f32 * 0.2).sin());
            }
            pcm.extend(vec![0.0f32; 8_000]);
            let mut ranges = [HummingVadRange::default(); 4];
            let rc = humming_vad_speech_ranges(
                pcm.as_ptr(),
                pcm.len(),
                16_000,
                -40.0,
                30,
                150,
                200,
                ranges.as_mut_ptr(),
                ranges.len(),
            );
            assert_eq!(rc, 1);
            assert!(ranges[0].start <= 8_000 && ranges[0].end >= 12_800);
        }
    }

    fn parse_bangla_vectors(json: &str) -> Vec<(String, String)> {
        fn skip_ws(b: &[u8], i: &mut usize) {
            while *i < b.len() && b[*i].is_ascii_whitespace() {
                *i += 1;
            }
        }
        fn parse_str(s: &str, i: &mut usize) -> String {
            let b = s.as_bytes();
            assert_eq!(b[*i], b'"', "expected quote at {}", *i);
            *i += 1;
            let mut out = String::new();
            while *i < b.len() {
                if b[*i] == b'"' {
                    *i += 1;
                    return out;
                }
                if b[*i] == b'\\' {
                    *i += 1;
                    match b[*i] {
                        b'"' => out.push('"'),
                        b'\\' => out.push('\\'),
                        b'/' => out.push('/'),
                        b'n' => out.push('\n'),
                        b'r' => out.push('\r'),
                        b't' => out.push('\t'),
                        b'u' => {
                            let hex = &s[*i + 1..*i + 5];
                            let cp = u32::from_str_radix(hex, 16).unwrap();
                            out.push(char::from_u32(cp).unwrap());
                            *i += 4;
                        }
                        other => panic!("unsupported escape \\{}", other as char),
                    }
                    *i += 1;
                } else {
                    let ch = s[*i..].chars().next().unwrap();
                    out.push(ch);
                    *i += ch.len_utf8();
                }
            }
            panic!("unterminated JSON string");
        }
        let b = json.as_bytes();
        let mut i = 0;
        let mut rows = Vec::new();
        skip_ws(b, &mut i);
        assert_eq!(b[i], b'[');
        i += 1;
        loop {
            skip_ws(b, &mut i);
            if b[i] == b']' {
                break;
            }
            if b[i] == b',' {
                i += 1;
                continue;
            }
            assert_eq!(b[i], b'{');
            i += 1;
            let mut input = None;
            let mut expected = None;
            loop {
                skip_ws(b, &mut i);
                if b[i] == b'}' {
                    i += 1;
                    break;
                }
                if b[i] == b',' {
                    i += 1;
                    continue;
                }
                let key = parse_str(json, &mut i);
                skip_ws(b, &mut i);
                assert_eq!(b[i], b':');
                i += 1;
                skip_ws(b, &mut i);
                let val = parse_str(json, &mut i);
                match key.as_str() {
                    "input" => input = Some(val),
                    "expected" => expected = Some(val),
                    _ => {}
                }
            }
            rows.push((input.unwrap(), expected.unwrap()));
        }
        rows
    }

    #[test]
    fn shared_bangla_vectors() {
        let raw = include_str!("../../../core/testdata/bangla_vectors.json");
        let rows = parse_bangla_vectors(raw);
        assert!(rows.len() >= 30);
        for (inp, exp) in rows {
            assert_eq!(transliterate(&inp), exp, "mismatch for input={inp:?}");
        }
    }
}
