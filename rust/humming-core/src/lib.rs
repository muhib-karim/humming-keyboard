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
    use crate::ffi::*;
    use crate::vad::{speech_ranges, VadParams};

    #[test]
    fn bangla_phonetic_full_kotlin_parity() {
        for (inp, exp) in [
            ("ami", "আমি"), ("tumi", "তুমি"), ("kemon", "কেমন"), ("amar", "আমার"), ("ek", "এক"),
            ("bhalobashi", "ভালবাশি"), ("bangla", "বাংলা"), ("bangladesh", "বাংলাদেশ"),
            ("bangali", "বাঙালি"), ("korte", "কর্তে"), ("prem", "প্রেম"), ("byobohar", "ব্যবহার"),
            ("swamI", "স্বামী"), ("biggan", "বিজ্ঞান"), ("kkhoma", "ক্ষমা"), ("kt", "ক্ত"),
            ("bgh", "ব্ঘ"), ("ka t", "কা ত"), ("kot", "কত"), ("byk", "ব্যক"), ("swk", "স্বক"),
            ("boi", "বই"), ("bou", "বউ"), ("oi", "ঐ"), ("bOI", "বৈ"), ("ai", "আই"),
            ("onek", "অনেক"), ("wa", "ওয়া"), ("Wa", "ওয়া"), ("wi", "ওয়ি"), ("we", "ওয়ে"),
            ("wI", "ওয়ী"), ("wOI", "ওয়ৈ"), ("hawa", "হাওয়া"), ("w", "ও"), ("wk", "ওক"),
            ("Taka", "টাকা"), ("Dal", "ডাল"), ("karoN", "কারণ"), ("Ami", "আমি"), ("baRi", "বাড়ি"),
            ("123", "১২৩"), ("ami, tumi", "আমি, তুমি"), ("", ""),
        ] {
            assert_eq!(transliterate(inp), exp, "mismatch for input={inp:?}");
        }
        assert!(is_phonetic_input("ami") && is_phonetic_input("Taka"));
        assert!(!is_phonetic_input("a1") && !is_phonetic_input(""));
    }

    #[test]
    fn autocorrect_trie_and_bktree_transposition() {
        let eng = AutocorrectEngine::from_lexicon("keyboard\t950\nkeyboards\t400\nhello\t1200\nhelp\t900\nworld\t1100\nwhisper\t700\n");
        assert_eq!(eng.len(), 6);
        assert!(eng.contains_exact("keyboard") && !eng.contains_exact("keybaord"));
        assert_eq!(damerau_levenshtein("keybaord", "keyboard"), 1);
        let sugg = eng.suggest("keybaord", 2, 3);
        assert_eq!((sugg[0].word.as_str(), sugg[0].distance), ("keyboard", 1));
        let pref = eng.complete_prefix("key", 5);
        assert_eq!((pref.len(), pref[0].word.as_str()), (2, "keyboard"));
    }

    #[test]
    fn command_mode_intent_parser_cases() {
        for (inp, exp) in [
            ("um, scratch that.", CommandIntent::Undo),
            ("Please make it formal.", CommandIntent::Formal),
            ("make this shorter please", CommandIntent::Shorter),
            ("bullet points", CommandIntent::Bullets),
            ("Translate it to Spanish.", CommandIntent::Translate { language: "Spanish".into() }),
            ("change Tuesday to Thursday", CommandIntent::Replace { target: "Tuesday".into(), replacement: "Thursday".into() }),
            ("capitalize the word humming", CommandIntent::Capitalize { target: "humming".into() }),
            ("change Tuesday to tuesday", CommandIntent::None),
            ("normal dictated sentence without command", CommandIntent::None),
        ] {
            assert_eq!(classify_command(inp), exp);
        }
    }

    #[test]
    fn vad_finds_speech_and_drops_short_click() {
        let mut s = vec![0.0f32; 16_000];
        s.extend((0..8_000).map(|i| 0.3 * (i as f32 * 0.2).sin()));
        s.extend(vec![0.0f32; 16_000]);
        let r = speech_ranges(&s, 16_000, &VadParams::default());
        assert_eq!(r.len(), 1);
        assert!(r[0].0 <= 16_000 && r[0].1 >= 24_000);
        let mut click = vec![0.0f32; 16_000];
        click.extend((0..480).map(|i| 0.5 * (i as f32 * 0.2).sin()));
        click.extend(vec![0.0f32; 16_000]);
        assert!(speech_ranges(&click, 16_000, &VadParams::default()).is_empty());
    }

    #[test]
    fn c_abi_roundtrip() {
        unsafe {
            let mut out = [0u8; 64];
            let n = humming_bangla_transliterate(b"bangladesh".as_ptr(), 10, out.as_mut_ptr(), out.len());
            assert_eq!(std::str::from_utf8(&out[..n]).unwrap(), "বাংলাদেশ");
            let lex = b"humming\t500\nhuman\t300\n";
            let h = humming_autocorrect_new(lex.as_ptr(), lex.len());
            assert!(!h.is_null());
            let sn = humming_autocorrect_suggest(h, b"huming".as_ptr(), 6, 1, 2, out.as_mut_ptr(), out.len());
            assert_eq!(std::str::from_utf8(&out[..sn]).unwrap(), "humming");
            humming_autocorrect_free(h);
            assert_eq!(humming_command_classify(b"please make it formal".as_ptr(), 21), 5);
            let mut pcm = vec![0.0f32; 8_000];
            pcm.extend((0..4_800).map(|i| 0.3 * (i as f32 * 0.2).sin()));
            pcm.extend(vec![0.0f32; 8_000]);
            let mut ranges = [HummingVadRange::default(); 4];
            let rc = humming_vad_speech_ranges(pcm.as_ptr(), pcm.len(), 16_000, -40.0, 30, 150, 200, ranges.as_mut_ptr(), 4);
            assert_eq!(rc, 1);
            assert!(ranges[0].start <= 8_000 && ranges[0].end >= 12_800);
        }
    }

    fn parse_bangla_vectors(json: &str) -> Vec<(String, String)> {
        let b = json.as_bytes();
        let skip_ws = |i: &mut usize| while *i < b.len() && b[*i].is_ascii_whitespace() { *i += 1; };
        let parse_str = |i: &mut usize| -> String {
            assert_eq!(b[*i], b'"');
            *i += 1;
            let mut out = String::new();
            while *i < b.len() {
                if b[*i] == b'"' { *i += 1; return out; }
                if b[*i] == b'\\' {
                    *i += 1;
                    match b[*i] {
                        b'"' => out.push('"'), b'\\' => out.push('\\'), b'/' => out.push('/'),
                        b'n' => out.push('\n'), b'r' => out.push('\r'), b't' => out.push('\t'),
                        b'u' => {
                            out.push(char::from_u32(u32::from_str_radix(&json[*i + 1..*i + 5], 16).unwrap()).unwrap());
                            *i += 4;
                        }
                        other => panic!("unsupported escape \\{}", other as char),
                    }
                    *i += 1;
                } else {
                    let ch = json[*i..].chars().next().unwrap();
                    out.push(ch); *i += ch.len_utf8();
                }
            }
            panic!("unterminated JSON string");
        };
        let (mut i, mut rows) = (0usize, Vec::new());
        skip_ws(&mut i); assert_eq!(b[i], b'['); i += 1;
        loop {
            skip_ws(&mut i);
            if b[i] == b']' { break; }
            if b[i] == b',' { i += 1; continue; }
            assert_eq!(b[i], b'{'); i += 1;
            let (mut input, mut expected) = (None, None);
            loop {
                skip_ws(&mut i);
                if b[i] == b'}' { i += 1; break; }
                if b[i] == b',' { i += 1; continue; }
                let key = parse_str(&mut i);
                skip_ws(&mut i); assert_eq!(b[i], b':'); i += 1; skip_ws(&mut i);
                let val = parse_str(&mut i);
                match key.as_str() { "input" => input = Some(val), "expected" => expected = Some(val), _ => {} }
            }
            rows.push((input.unwrap(), expected.unwrap()));
        }
        rows
    }

    #[test]
    fn shared_bangla_vectors() {
        let rows = parse_bangla_vectors(include_str!("../../../core/testdata/bangla_vectors.json"));
        assert!(rows.len() >= 30);
        for (inp, exp) in rows { assert_eq!(transliterate(&inp), exp, "mismatch for input={inp:?}"); }
    }
}
