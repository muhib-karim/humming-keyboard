pub mod autocorrect;
pub mod bangla;
pub mod cleanup_fast;
pub mod command;
pub mod dot_scope;
pub mod ffi;
pub mod spoken_numbers;
pub mod vad;

#[cfg(feature = "wasm")]
pub mod wasm;

#[cfg(test)]
mod tests {
    use crate::autocorrect::{damerau_levenshtein, AutocorrectEngine};
    use crate::bangla::{is_phonetic_input, transliterate};
    use crate::cleanup_fast::{fast_cleanup_pass, normalize_spacing_fast, remove_fillers_fast, remove_repeats_fast};
    use crate::command::{classify_command, CommandIntent};
    use crate::dot_scope::{dot_scope_frame, DotScopeMode, DotScopeState, DOT_SCOPE_ROWS};
    use crate::ffi::*;
    use crate::spoken_numbers::spoken_numbers;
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

    fn parse_spoken_number_vectors(json: &str) -> Vec<(String, String, Vec<String>)> {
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
            let (mut input, mut expected, mut protected) = (None, None, Vec::new());
            loop {
                skip_ws(&mut i);
                if b[i] == b'}' { i += 1; break; }
                if b[i] == b',' { i += 1; continue; }
                let key = parse_str(&mut i);
                skip_ws(&mut i); assert_eq!(b[i], b':'); i += 1; skip_ws(&mut i);
                if key == "protected_terms" {
                    assert_eq!(b[i], b'['); i += 1;
                    loop {
                        skip_ws(&mut i);
                        if b[i] == b']' { i += 1; break; }
                        if b[i] == b',' { i += 1; continue; }
                        protected.push(parse_str(&mut i));
                    }
                } else {
                    let val = parse_str(&mut i);
                    match key.as_str() { "input" => input = Some(val), "expected" => expected = Some(val), _ => {} }
                }
            }
            rows.push((input.unwrap(), expected.unwrap(), protected));
        }
        rows
    }

    #[test]
    fn shared_spoken_numbers_vectors() {
        let rows = parse_spoken_number_vectors(include_str!("../../../core/testdata/spoken_numbers_vectors.json"));
        assert!(rows.len() >= 40, "expected >= 40 spoken number vectors, got {}", rows.len());
        for (inp, exp, prot) in rows {
            let refs: Vec<&str> = prot.iter().map(String::as_str).collect();
            assert_eq!(spoken_numbers(&inp, &refs), exp, "spoken_numbers mismatch for input={inp:?} protected={prot:?}");
        }
    }

    #[test]
    fn cleanup_fast_fillers_repeats_and_spacing() {
        assert_eq!(remove_fillers_fast("I, uh, think"), "I think");
        assert_eq!(remove_fillers_fast("well, erm, maybe"), "well, maybe");
        assert_eq!(remove_fillers_fast("she went to the ER"), "she went to the ER");
        assert_eq!(remove_fillers_fast("um, ah, hmm, ok"), "ok");
        assert_eq!(remove_repeats_fast("I I need"), "I need");
        assert_eq!(remove_repeats_fast("that that"), "that that");
        assert_eq!(remove_repeats_fast("It is. It is fine"), "It is. It is fine");
        assert_eq!(normalize_spacing_fast("hello , world .  wait,what"), "hello, world. wait, what");
        assert_eq!(normalize_spacing_fast("15,000 at 7:15 PM"), "15,000 at 7:15 PM");
        assert_eq!(fast_cleanup_pass("um five five five one two three four five six seven", true, true, true, &[]), "555-123-4567");
        assert_eq!(fast_cleanup_pass("I I need twenty twenty six", true, true, true, &[]), "I need 2026");
    }

    #[test]
    fn dot_scope_modes_and_bounds() {
        let mut st = DotScopeState::new(12);
        let idle = st.step(0.5, 0.016, DotScopeMode::Idle);
        assert_eq!(idle.len(), 12 * DOT_SCOPE_ROWS);
        assert!(idle.iter().all(|&a| a == 0.0));

        let prep = st.step(0.0, 0.016, DotScopeMode::Preparing);
        assert!(prep.iter().all(|&a| a.is_finite() && (0.0..=1.0).contains(&a)));
        assert!(prep[3 * 12] > prep[0]);

        let rec = st.step(0.25, 0.016, DotScopeMode::Recording);
        assert!(rec.iter().all(|&a| a.is_finite() && (0.0..=1.0).contains(&a)));
        assert!(st.levels()[11] > 0.9);

        let proc_f = st.step(f32::NAN, f32::NAN, DotScopeMode::Processing);
        assert!(proc_f.iter().all(|&a| a.is_finite() && (0.0..=1.0).contains(&a)));

        st.clear();
        assert_eq!(st.tick(), 0);
        assert!(st.levels().iter().all(|&l| l == 0.0));

        let mut frame = vec![0.0f32; 8 * DOT_SCOPE_ROWS];
        dot_scope_frame(&[f32::NAN, 1.0], 8, 2, DotScopeMode::Recording, &mut frame);
        assert!(frame.iter().all(|&a| a.is_finite() && (0.0..=1.0).contains(&a)));
        assert!(DotScopeState::new(0).step(0.5, 0.016, DotScopeMode::Recording).is_empty());
    }

    #[test]
    fn c_abi_v33_roundtrip() {
        unsafe {
            let mut out = [0u8; 128];
            let inp = b"fifteen dollars and forty cents";
            let n = humming_spoken_numbers(inp.as_ptr(), inp.len(), out.as_mut_ptr(), out.len());
            assert_eq!(std::str::from_utf8(&out[..n]).unwrap(), "$15.40");

            let fg = b"five guys";
            let prot = b"Five Guys, Other Term";
            let pn = humming_spoken_numbers_protected(fg.as_ptr(), fg.len(), prot.as_ptr(), prot.len(), out.as_mut_ptr(), out.len());
            assert_eq!(std::str::from_utf8(&out[..pn]).unwrap(), "five guys");

            let raw = b"um I I need twenty five dogs";
            let cn = humming_cleanup_fast(raw.as_ptr(), raw.len(), 0b111, out.as_mut_ptr(), out.len());
            assert_eq!(std::str::from_utf8(&out[..cn]).unwrap(), "I need 25 dogs");

            let req = humming_dot_scope_frame(std::ptr::null(), 0, 10, 1, 2, std::ptr::null_mut(), 0);
            assert_eq!(req, 10 * DOT_SCOPE_ROWS);
            let mut alphas = [0.0f32; 10 * DOT_SCOPE_ROWS];
            let written = humming_dot_scope_frame(std::ptr::null(), 0, 10, 1, 0, alphas.as_mut_ptr(), alphas.len());
            assert_eq!(written, 10 * DOT_SCOPE_ROWS);
            assert!(alphas.iter().all(|&a| a == 0.0));
        }
    }
}
