//! Zero-regex, single-pass deterministic English spoken-number inverse text normalization (ITN).

struct Token<'a> {
    ws_before: &'a str,
    raw: &'a str,
    lead: &'a str,
    core: &'a str,
    tail: &'a str,
    lower: String,
}

fn split_affixes(raw: &str) -> (&str, &str, &str) {
    let lead_end = raw
        .char_indices()
        .find(|(_, c)| c.is_alphanumeric() || *c == '$')
        .map_or(raw.len(), |(i, _)| i);
    let rest = &raw[lead_end..];
    if rest.is_empty() {
        return (raw, "", "");
    }
    let tail_start = rest
        .char_indices()
        .rev()
        .find(|(_, c)| c.is_alphanumeric() || *c == '%' || *c == '\'' || *c == '\u{2019}')
        .map_or(0, |(i, c)| i + c.len_utf8());
    (&raw[..lead_end], &rest[..tail_start], &rest[tail_start..])
}

fn tokenize(text: &str) -> (Vec<Token<'_>>, &str) {
    let mut tokens = Vec::new();
    let mut i = 0;
    let len = text.len();
    while i < len {
        let ws_start = i;
        while i < len {
            let ch = text[i..].chars().next().unwrap();
            if ch.is_whitespace() {
                i += ch.len_utf8();
            } else {
                break;
            }
        }
        let ws_before = &text[ws_start..i];
        if i >= len {
            return (tokens, ws_before);
        }
        let tok_start = i;
        while i < len {
            let ch = text[i..].chars().next().unwrap();
            if ch.is_whitespace() {
                break;
            }
            i += ch.len_utf8();
        }
        let raw = &text[tok_start..i];
        let (lead, core, tail) = split_affixes(raw);
        tokens.push(Token {
            ws_before,
            raw,
            lead,
            core,
            tail,
            lower: core.to_ascii_lowercase(),
        });
    }
    (tokens, "")
}

#[inline]
fn parse_unit(w: &str) -> Option<u64> {
    match w {
        "zero" => Some(0),
        "one" => Some(1),
        "two" => Some(2),
        "three" => Some(3),
        "four" => Some(4),
        "five" => Some(5),
        "six" => Some(6),
        "seven" => Some(7),
        "eight" => Some(8),
        "nine" => Some(9),
        _ => None,
    }
}

#[inline]
fn parse_digit_or_oh(w: &str) -> Option<char> {
    match w {
        "zero" | "oh" => Some('0'),
        "one" => Some('1'),
        "two" => Some('2'),
        "three" => Some('3'),
        "four" => Some('4'),
        "five" => Some('5'),
        "six" => Some('6'),
        "seven" => Some('7'),
        "eight" => Some('8'),
        "nine" => Some('9'),
        _ => None,
    }
}

#[inline]
fn parse_teen(w: &str) -> Option<u64> {
    match w {
        "ten" => Some(10),
        "eleven" => Some(11),
        "twelve" => Some(12),
        "thirteen" => Some(13),
        "fourteen" => Some(14),
        "fifteen" => Some(15),
        "sixteen" => Some(16),
        "seventeen" => Some(17),
        "eighteen" => Some(18),
        "nineteen" => Some(19),
        _ => None,
    }
}

#[inline]
fn parse_ten(w: &str) -> Option<u64> {
    match w {
        "twenty" => Some(20),
        "thirty" => Some(30),
        "forty" => Some(40),
        "fifty" => Some(50),
        "sixty" => Some(60),
        "seventy" => Some(70),
        "eighty" => Some(80),
        "ninety" => Some(90),
        _ => None,
    }
}

#[inline]
fn parse_ordinal_word(w: &str) -> Option<u64> {
    match w {
        "first" => Some(1),
        "second" => Some(2),
        "third" => Some(3),
        "fourth" => Some(4),
        "fifth" => Some(5),
        "sixth" => Some(6),
        "seventh" => Some(7),
        "eighth" => Some(8),
        "ninth" => Some(9),
        "tenth" => Some(10),
        "eleventh" => Some(11),
        "twelfth" => Some(12),
        "thirteenth" => Some(13),
        "fourteenth" => Some(14),
        "fifteenth" => Some(15),
        "sixteenth" => Some(16),
        "seventeenth" => Some(17),
        "eighteenth" => Some(18),
        "nineteenth" => Some(19),
        "twentieth" => Some(20),
        "thirtieth" => Some(30),
        _ => None,
    }
}

#[inline]
fn ordinal_suffix(n: u64) -> &'static str {
    match n % 100 {
        11 | 12 | 13 => "th",
        _ => match n % 10 {
            1 => "st",
            2 => "nd",
            3 => "rd",
            _ => "th",
        },
    }
}

#[inline]
fn is_month(w: &str) -> bool {
    matches!(
        w,
        "january"
            | "february"
            | "march"
            | "april"
            | "may"
            | "june"
            | "july"
            | "august"
            | "september"
            | "october"
            | "november"
            | "december"
    )
}

#[inline]
fn is_large_scale(w: &str) -> bool {
    matches!(w, "million" | "billion" | "trillion")
}

#[inline]
fn is_time_marker(w: &str) -> Option<&'static str> {
    match w {
        "am" | "a.m" => Some("AM"),
        "pm" | "p.m" => Some("PM"),
        _ => None,
    }
}

#[inline]
fn is_currency_word(w: &str) -> bool {
    matches!(w, "dollar" | "dollars" | "cent" | "cents")
}

#[inline]
fn is_number_word(w: &str) -> bool {
    parse_unit(w).is_some()
        || parse_teen(w).is_some()
        || parse_ten(w).is_some()
        || matches!(w, "hundred" | "thousand")
        || is_large_scale(w)
}

#[inline]
fn is_digit_or_number(tok: &Token<'_>) -> bool {
    is_number_word(&tok.lower)
        || (!tok.core.is_empty() && tok.core.bytes().all(|b| b.is_ascii_digit()))
}

#[inline]
fn starts_upper(core: &str) -> bool {
    core.chars().next().is_some_and(|c| c.is_ascii_uppercase())
}

#[inline]
fn can_continue(tokens: &[Token<'_>], protected: &[bool], prev: usize, next: usize) -> bool {
    next < tokens.len()
        && !protected[next]
        && tokens[prev].tail.is_empty()
        && tokens[next].lead.is_empty()
        && !tokens[next].ws_before.contains('\n')
}

#[inline]
fn format_int(n: u64) -> String {
    if n < 10_000 {
        return n.to_string();
    }
    let s = n.to_string();
    let mut out = String::with_capacity(s.len() + s.len() / 3);
    for (i, ch) in s.chars().enumerate() {
        if i > 0 && (s.len() - i) % 3 == 0 {
            out.push(',');
        }
        out.push(ch);
    }
    out
}

fn norm_alnum(s: &str) -> String {
    s.chars()
        .filter(|c| c.is_alphanumeric())
        .flat_map(char::to_lowercase)
        .collect()
}

fn mark_protected_terms(tokens: &[Token<'_>], terms: &[&str], mask: &mut [bool]) {
    let normalized_tokens: Vec<String> = tokens.iter().map(|t| norm_alnum(t.core)).collect();
    for term in terms {
        let words: Vec<String> = term
            .split(|c: char| c.is_whitespace() || c == '-' || c == '_')
            .map(norm_alnum)
            .filter(|w| !w.is_empty())
            .collect();
        if words.is_empty() {
            continue;
        }
        let joined = words.concat();
        for i in 0..tokens.len() {
            if normalized_tokens[i] == joined && words.len() > 1 {
                mask[i] = true;
            }
            if i + words.len() <= tokens.len()
                && normalized_tokens[i..i + words.len()]
                    .iter()
                    .zip(words.iter())
                    .all(|(a, b)| a == b)
            {
                for m in &mut mask[i..i + words.len()] {
                    *m = true;
                }
            }
        }
    }
}

fn mark_proper_nouns(tokens: &[Token<'_>], mask: &mut [bool]) {
    let mut i = 0;
    while i < tokens.len() {
        if !starts_upper(tokens[i].core) || is_month(&tokens[i].lower) {
            i += 1;
            continue;
        }
        let run_start = i;
        let mut run_end = i + 1;
        while run_end < tokens.len()
            && tokens[run_end - 1].tail.is_empty()
            && tokens[run_end].lead.is_empty()
            && !tokens[run_end].ws_before.contains('\n')
            && starts_upper(tokens[run_end].core)
        {
            run_end += 1;
        }
        if run_end - run_start >= 2 {
            let has_non_num_cap = tokens[run_start..run_end].iter().any(|t| {
                !is_number_word(&t.lower)
                    && !is_month(&t.lower)
                    && !is_currency_word(&t.lower)
                    && is_time_marker(&t.lower).is_none()
                    && t.lower != "percent"
                    && t.lower != "o'clock"
                    && parse_ordinal_word(&t.lower).is_none()
            });
            if has_non_num_cap {
                for m in &mut mask[run_start..run_end] {
                    *m = true;
                }
            }
        }
        i = run_end;
    }
}

fn is_arith_op(tokens: &[Token<'_>], idx: usize) -> Option<usize> {
    match tokens[idx].lower.as_str() {
        "minus" | "plus" | "times" | "equals" => Some(idx + 1),
        "divided" if idx + 1 < tokens.len() && tokens[idx + 1].lower == "by" => Some(idx + 2),
        _ => None,
    }
}

fn mark_arithmetic(tokens: &[Token<'_>], mask: &mut [bool]) {
    let mut i = 1;
    while i < tokens.len() {
        if let Some(after_op) = is_arith_op(tokens, i) {
            let prev_ok = tokens[i - 1].tail.is_empty()
                && !tokens[i].ws_before.contains('\n')
                && is_digit_or_number(&tokens[i - 1]);
            let next_ok = after_op < tokens.len()
                && tokens[after_op - 1].tail.is_empty()
                && is_digit_or_number(&tokens[after_op]);
            if prev_ok && next_ok {
                let mut start = i - 1;
                while start > 0
                    && tokens[start - 1].tail.is_empty()
                    && is_number_word(&tokens[start - 1].lower)
                {
                    start -= 1;
                }
                let mut end = after_op + 1;
                while end < tokens.len()
                    && tokens[end - 1].tail.is_empty()
                    && is_number_word(&tokens[end].lower)
                {
                    end += 1;
                }
                loop {
                    if end + 1 < tokens.len() && tokens[end - 1].tail.is_empty() {
                        if let Some(next_op_end) = is_arith_op(tokens, end) {
                            if next_op_end < tokens.len() && is_digit_or_number(&tokens[next_op_end]) {
                                end = next_op_end + 1;
                                while end < tokens.len()
                                    && tokens[end - 1].tail.is_empty()
                                    && is_number_word(&tokens[end].lower)
                                {
                                    end += 1;
                                }
                                continue;
                            }
                        } else if tokens[end].lower == "is" && is_digit_or_number(&tokens[end + 1]) {
                            end += 2;
                            while end < tokens.len()
                                && tokens[end - 1].tail.is_empty()
                                && is_number_word(&tokens[end].lower)
                            {
                                end += 1;
                            }
                            continue;
                        }
                    }
                    break;
                }
                for m in &mut mask[start..end] {
                    *m = true;
                }
                i = end;
                continue;
            }
        }
        i += 1;
    }
}

fn parse_ordinal_date(tokens: &[Token<'_>], protected: &[bool], start: usize) -> Option<(u64, usize)> {
    if start >= tokens.len() || protected[start] {
        return None;
    }
    if let Some(n) = parse_ordinal_word(&tokens[start].lower) {
        return (1..=31).contains(&n).then_some((n, start + 1));
    }
    if let Some(t) = parse_ten(&tokens[start].lower) {
        if (t == 20 || t == 30) && can_continue(tokens, protected, start, start + 1) {
            if let Some(u) = parse_ordinal_word(&tokens[start + 1].lower) {
                if (1..=9).contains(&u) {
                    let val = t + u;
                    return (1..=31).contains(&val).then_some((val, start + 2));
                }
            }
        }
    }
    None
}

fn parse_under_100(tokens: &[Token<'_>], protected: &[bool], start: usize) -> Option<(u64, usize)> {
    if start >= tokens.len() || protected[start] {
        return None;
    }
    let w = tokens[start].lower.as_str();
    if let Some(u) = parse_unit(w) {
        return Some((u, start + 1));
    }
    if let Some(tn) = parse_teen(w) {
        return Some((tn, start + 1));
    }
    if let Some(t) = parse_ten(w) {
        if can_continue(tokens, protected, start, start + 1) {
            if let Some(u) = parse_unit(&tokens[start + 1].lower) {
                if u >= 1 {
                    return Some((t + u, start + 2));
                }
            }
        }
        return Some((t, start + 1));
    }
    None
}

fn parse_under_1000(tokens: &[Token<'_>], protected: &[bool], start: usize) -> Option<(u64, usize)> {
    if start >= tokens.len() || protected[start] {
        return None;
    }
    let mut pos = start;
    let mut value: u64;

    if tokens[pos].lower == "a"
        && can_continue(tokens, protected, pos, pos + 1)
        && tokens[pos + 1].lower == "hundred"
    {
        value = 100;
        pos += 2;
    } else if let Some(u) = parse_unit(&tokens[pos].lower) {
        if u >= 1
            && can_continue(tokens, protected, pos, pos + 1)
            && tokens[pos + 1].lower == "hundred"
        {
            value = u * 100;
            pos += 2;
        } else {
            return Some((u, pos + 1));
        }
    } else if let Some(tn) = parse_teen(&tokens[pos].lower) {
        if can_continue(tokens, protected, pos, pos + 1) && tokens[pos + 1].lower == "hundred" {
            value = tn * 100;
            pos += 2;
        } else {
            return Some((tn, pos + 1));
        }
    } else if let Some((v, next)) = parse_under_100(tokens, protected, pos) {
        return Some((v, next));
    } else {
        return None;
    }

    let mut rest_pos = pos;
    if can_continue(tokens, protected, pos - 1, pos) && tokens[pos].lower == "and" {
        rest_pos = pos + 1;
    }
    if rest_pos == pos || can_continue(tokens, protected, pos, rest_pos) {
        if can_continue(tokens, protected, rest_pos - 1, rest_pos) {
            if let Some((rem, next)) = parse_under_100(tokens, protected, rest_pos) {
                if rem > 0 {
                    value += rem;
                    pos = next;
                }
            }
        }
    }

    Some((value, pos))
}

fn parse_cardinal(tokens: &[Token<'_>], protected: &[bool], start: usize) -> Option<(u64, usize)> {
    if start >= tokens.len() || protected[start] {
        return None;
    }
    if tokens[start].lower == "a"
        && can_continue(tokens, protected, start, start + 1)
        && tokens[start + 1].lower == "thousand"
    {
        let mut pos = start + 2;
        let mut total = 1_000u64;
        let mut rest_pos = pos;
        if can_continue(tokens, protected, pos - 1, pos) && tokens[pos].lower == "and" {
            rest_pos = pos + 1;
        }
        if can_continue(tokens, protected, rest_pos - 1, rest_pos) {
            if let Some((rem, next)) = parse_under_1000(tokens, protected, rest_pos) {
                if rem > 0 {
                    total += rem;
                    pos = next;
                }
            }
        }
        return Some((total, pos));
    }

    let (first, mut pos) = parse_under_1000(tokens, protected, start)?;
    let mut total = first;

    if can_continue(tokens, protected, pos - 1, pos) && tokens[pos].lower == "thousand" && first > 0
    {
        total = first * 1_000;
        pos += 1;
        let mut rest_pos = pos;
        if can_continue(tokens, protected, pos - 1, pos) && tokens[pos].lower == "and" {
            rest_pos = pos + 1;
        }
        if can_continue(tokens, protected, rest_pos - 1, rest_pos) {
            if let Some((rem, next)) = parse_under_1000(tokens, protected, rest_pos) {
                if rem > 0 {
                    total += rem;
                    pos = next;
                }
            }
        }
    }

    Some((total, pos))
}

fn parse_year(tokens: &[Token<'_>], protected: &[bool], start: usize) -> Option<(u64, usize)> {
    if start >= tokens.len() || protected[start] {
        return None;
    }
    let century = match tokens[start].lower.as_str() {
        "eleven" => 11,
        "twelve" => 12,
        "thirteen" => 13,
        "fourteen" => 14,
        "fifteen" => 15,
        "sixteen" => 16,
        "seventeen" => 17,
        "eighteen" => 18,
        "nineteen" => 19,
        "twenty" => 20,
        _ => return None,
    };
    if !can_continue(tokens, protected, start, start + 1) {
        return None;
    }
    let (tail_val, end) = if tokens[start + 1].lower == "oh"
        && can_continue(tokens, protected, start + 1, start + 2)
    {
        let u = parse_unit(&tokens[start + 2].lower)?;
        if u == 0 {
            return None;
        }
        (u, start + 3)
    } else if let Some((v, next)) = parse_under_100(tokens, protected, start + 1) {
        if v < 10 {
            return None;
        }
        (v, next)
    } else {
        return None;
    };
    if can_continue(tokens, protected, end - 1, end) {
        let after = tokens[end].lower.as_str();
        if is_currency_word(after)
            || is_large_scale(after)
            || after == "percent"
            || after == "point"
            || is_time_marker(after).is_some()
        {
            return None;
        }
    }
    Some((century * 100 + tail_val, end))
}

fn parse_time(tokens: &[Token<'_>], protected: &[bool], start: usize) -> Option<(String, usize)> {
    let (hour, h_end) = parse_under_100(tokens, protected, start)?;
    if !(1..=12).contains(&hour) || !can_continue(tokens, protected, h_end - 1, h_end) {
        return None;
    }
    if tokens[h_end].lower == "o'clock" {
        return Some((format!("{hour} o'clock"), h_end + 1));
    }
    if let Some(marker) = is_time_marker(&tokens[h_end].lower) {
        return Some((format!("{hour} {marker}"), h_end + 1));
    }
    // Hour + minute + AM/PM (e.g., "seven fifteen pm", "six forty five pm", "seven oh five pm").
    if tokens[h_end].lower == "oh" && can_continue(tokens, protected, h_end, h_end + 1) {
        if let Some(u) = parse_unit(&tokens[h_end + 1].lower) {
            if u <= 9 && can_continue(tokens, protected, h_end + 1, h_end + 2) {
                if let Some(marker) = is_time_marker(&tokens[h_end + 2].lower) {
                    return Some((format!("{hour}:{u:02} {marker}"), h_end + 3));
                }
            }
        }
    } else if let Some((min, m_end)) = parse_under_100(tokens, protected, h_end) {
        if (10..=59).contains(&min) && can_continue(tokens, protected, m_end - 1, m_end) {
            if let Some(marker) = is_time_marker(&tokens[m_end].lower) {
                return Some((format!("{hour}:{min:02} {marker}"), m_end + 1));
            }
        }
    }
    None
}

fn parse_decimal(
    tokens: &[Token<'_>],
    protected: &[bool],
    start: usize,
) -> Option<(String, usize)> {
    let (int_val, mut pos) = parse_cardinal(tokens, protected, start)?;
    if !can_continue(tokens, protected, pos - 1, pos) || tokens[pos].lower != "point" {
        return None;
    }
    let mut out = format_int(int_val);
    let mut segments = 0usize;
    while can_continue(tokens, protected, pos - 1, pos) && tokens[pos].lower == "point" {
        let seg_start = pos + 1;
        if !can_continue(tokens, protected, pos, seg_start) {
            break;
        }
        // Try compound 10..=99 first when next is a teen or ten (e.g., "one point twenty one").
        if parse_teen(&tokens[seg_start].lower).is_some()
            || parse_ten(&tokens[seg_start].lower).is_some()
        {
            if let Some((v, next)) = parse_under_100(tokens, protected, seg_start) {
                out.push('.');
                out.push_str(&v.to_string());
                pos = next;
                segments += 1;
                continue;
            }
        }
        // Otherwise consume a run of single digit words / "oh" (e.g., "two point oh five").
        let mut d_pos = seg_start;
        let mut digits = String::new();
        while d_pos < tokens.len()
            && (d_pos == seg_start || can_continue(tokens, protected, d_pos - 1, d_pos))
        {
            if let Some(ch) = parse_digit_or_oh(&tokens[d_pos].lower) {
                digits.push(ch);
                d_pos += 1;
            } else {
                break;
            }
        }
        if digits.is_empty() {
            break;
        }
        out.push('.');
        out.push_str(&digits);
        pos = d_pos;
        segments += 1;
    }
    (segments > 0).then_some((out, pos))
}

fn parse_digit_run(
    tokens: &[Token<'_>],
    protected: &[bool],
    start: usize,
) -> Option<(String, usize)> {
    let mut pos = start;
    let mut digits = String::new();
    while pos < tokens.len()
        && (pos == start || can_continue(tokens, protected, pos - 1, pos))
        && !protected[pos]
    {
        if let Some(ch) = parse_digit_or_oh(&tokens[pos].lower) {
            digits.push(ch);
            pos += 1;
        } else {
            break;
        }
    }
    if digits.len() < 3 {
        return None;
    }
    if digits.len() == 10 {
        let formatted = format!("{}-{}-{}", &digits[0..3], &digits[3..6], &digits[6..10]);
        return Some((formatted, pos));
    }
    Some((digits, pos))
}

fn is_unit_word(w: &str) -> bool {
    matches!(
        w,
        "foot"
            | "feet"
            | "inch"
            | "inches"
            | "mile"
            | "miles"
            | "yard"
            | "yards"
            | "meter"
            | "meters"
            | "metre"
            | "metres"
            | "cm"
            | "mm"
            | "km"
            | "kilometer"
            | "kilometers"
            | "pound"
            | "pounds"
            | "lb"
            | "lbs"
            | "ounce"
            | "ounces"
            | "oz"
            | "gram"
            | "grams"
            | "kg"
            | "kilogram"
            | "kilograms"
            | "ton"
            | "tons"
            | "cup"
            | "cups"
            | "liter"
            | "liters"
            | "litre"
            | "litres"
            | "gallon"
            | "gallons"
            | "second"
            | "seconds"
            | "sec"
            | "secs"
            | "minute"
            | "minutes"
            | "min"
            | "mins"
            | "hour"
            | "hours"
            | "hr"
            | "hrs"
            | "day"
            | "days"
            | "week"
            | "weeks"
            | "month"
            | "months"
            | "year"
            | "years"
            | "degree"
            | "degrees"
            | "step"
            | "steps"
            | "page"
            | "pages"
            | "line"
            | "lines"
            | "word"
            | "words"
            | "file"
            | "files"
            | "item"
            | "items"
            | "option"
            | "options"
            | "thing"
            | "things"
            | "time"
            | "times"
            | "way"
            | "ways"
            | "point"
            | "points"
            | "ticket"
            | "tickets"
            | "seat"
            | "seats"
            | "room"
            | "rooms"
            | "floor"
            | "floors"
            | "block"
            | "blocks"
            | "star"
            | "stars"
            | "byte"
            | "bytes"
            | "bit"
            | "bits"
            | "pixel"
            | "pixels"
            | "buck"
            | "bucks"
            | "euro"
            | "euros"
    )
}

fn is_plural_counted_noun(w: &str) -> bool {
    if is_unit_word(w) {
        return true;
    }
    if matches!(
        w,
        "people" | "children" | "men" | "women" | "teeth" | "geese" | "sheep" | "fish"
    ) {
        return true;
    }
    if w.len() < 3 || !w.ends_with('s') || !w.bytes().all(|b| b.is_ascii_lowercase()) {
        return false;
    }
    !matches!(
        w,
        "is" | "as"
            | "us"
            | "has"
            | "was"
            | "his"
            | "this"
            | "its"
            | "does"
            | "yes"
            | "thus"
            | "plus"
            | "minus"
            | "times"
            | "equals"
            | "across"
            | "always"
            | "perhaps"
            | "sometimes"
            | "ours"
            | "yours"
            | "theirs"
            | "hers"
            | "less"
    )
}

fn is_guarded_before_one(tokens: &[Token<'_>], idx: usize) -> bool {
    if idx == 0 || !tokens[idx - 1].tail.is_empty() {
        return false;
    }
    matches!(
        tokens[idx - 1].lower.as_str(),
        "no" | "any"
            | "some"
            | "every"
            | "each"
            | "that"
            | "this"
            | "which"
            | "another"
            | "only"
            | "number"
            | "the"
    )
}

fn push_span(out: &mut String, tokens: &[Token<'_>], start: usize, end: usize, body: &str) {
    out.push_str(tokens[start].ws_before);
    out.push_str(tokens[start].lead);
    out.push_str(body);
    out.push_str(tokens[end - 1].tail);
}

fn push_raw(out: &mut String, tok: &Token<'_>) {
    out.push_str(tok.ws_before);
    out.push_str(tok.raw);
}

pub fn spoken_numbers(text: &str, protected: &[&str]) -> String {
    if text.is_empty() {
        return String::new();
    }
    let (tokens, trailing_ws) = tokenize(text);
    if tokens.is_empty() {
        return text.to_string();
    }

    let mut mask = vec![false; tokens.len()];
    mark_protected_terms(&tokens, protected, &mut mask);
    mark_proper_nouns(&tokens, &mut mask);
    mark_arithmetic(&tokens, &mut mask);

    let mut out = String::with_capacity(text.len());
    let mut i = 0;
    while i < tokens.len() {
        if mask[i] || tokens[i].core.is_empty() {
            push_raw(&mut out, &tokens[i]);
            i += 1;
            continue;
        }
        // Leave already-formatted numbers/currencies untouched.
        if tokens[i].core.contains('$')
            || tokens[i].core.bytes().any(|b| b.is_ascii_digit())
        {
            push_raw(&mut out, &tokens[i]);
            i += 1;
            continue;
        }

        // 1. Date: "<Month> <ordinal 1..=31>" -> "November 22nd"
        if is_month(&tokens[i].lower) && can_continue(&tokens, &mask, i, i + 1) {
            if let Some((day, end)) = parse_ordinal_date(&tokens, &mask, i + 1) {
                let formatted = format!("{} {}{}", tokens[i].core, day, ordinal_suffix(day));
                push_span(&mut out, &tokens, i, end, &formatted);
                i = end;
                continue;
            }
        }

        // 2. Date: "the <ordinal 1..=31> of <Month>" -> "the 4th of July"
        if i > 0 && tokens[i - 1].lower == "the" && tokens[i - 1].tail.is_empty() {
            if let Some((day, end)) = parse_ordinal_date(&tokens, &mask, i) {
                if can_continue(&tokens, &mask, end - 1, end)
                    && tokens[end].lower == "of"
                    && can_continue(&tokens, &mask, end, end + 1)
                    && is_month(&tokens[end + 1].lower)
                {
                    let formatted = format!("{}{}", day, ordinal_suffix(day));
                    push_span(&mut out, &tokens, i, end, &formatted);
                    i = end;
                    continue;
                }
            }
        }

        // 3. Years: "nineteen ninety nine" -> "1999", "twenty twenty six" -> "2026"
        if let Some((year, end)) = parse_year(&tokens, &mask, i) {
            push_span(&mut out, &tokens, i, end, &year.to_string());
            i = end;
            continue;
        }

        // 4. Optional leading sign: "minus" / "negative"
        let (has_sign, num_start) = if matches!(tokens[i].lower.as_str(), "minus" | "negative")
            && can_continue(&tokens, &mask, i, i + 1)
        {
            (true, i + 1)
        } else {
            (false, i)
        };
        let sign = if has_sign { "-" } else { "" };

        // 5. Times with markers (unsigned only): "six am", "seven fifteen pm", "nine o'clock"
        if !has_sign {
            if let Some((formatted, end)) = parse_time(&tokens, &mask, i) {
                push_span(&mut out, &tokens, i, end, &formatted);
                i = end;
                continue;
            }
        }

        // 6. Decimals / versions (+ optional percent or large scale)
        if let Some((dec, mut end)) = parse_decimal(&tokens, &mask, num_start) {
            let mut body = format!("{sign}{dec}");
            if can_continue(&tokens, &mask, end - 1, end) {
                if tokens[end].lower == "percent" {
                    body.push('%');
                    end += 1;
                } else if is_large_scale(&tokens[end].lower) {
                    body.push(' ');
                    body.push_str(&tokens[end].lower);
                    end += 1;
                }
            }
            push_span(&mut out, &tokens, i, end, &body);
            i = end;
            continue;
        }

        // 7. Money: "<num> dollar(s) [and <cents> cent(s)]"
        if let Some((val, mut end)) = parse_cardinal(&tokens, &mask, num_start) {
            if can_continue(&tokens, &mask, end - 1, end) {
                let next_w = tokens[end].lower.as_str();
                if matches!(next_w, "dollar" | "dollars") {
                    end += 1;
                    let mut body = format!("{sign}${}", format_int(val));
                    let mut cents_pos = end;
                    if can_continue(&tokens, &mask, end - 1, end) && tokens[end].lower == "and" {
                        cents_pos = end + 1;
                    }
                    if cents_pos != end && can_continue(&tokens, &mask, cents_pos - 1, cents_pos) {
                        if let Some((cents, c_end)) = parse_under_100(&tokens, &mask, cents_pos) {
                            if can_continue(&tokens, &mask, c_end - 1, c_end)
                                && matches!(tokens[c_end].lower.as_str(), "cent" | "cents")
                            {
                                body = format!("{sign}${}.{:02}", format_int(val), cents);
                                end = c_end + 1;
                            }
                        }
                    }
                    push_span(&mut out, &tokens, i, end, &body);
                    i = end;
                    continue;
                }
                if next_w == "percent" {
                    let body = format!("{sign}{}%", format_int(val));
                    push_span(&mut out, &tokens, i, end + 1, &body);
                    i = end + 1;
                    continue;
                }
                if is_large_scale(next_w) {
                    let body = format!("{sign}{} {next_w}", format_int(val));
                    push_span(&mut out, &tokens, i, end + 1, &body);
                    i = end + 1;
                    continue;
                }
            }
        }

        // 8. Digit runs & 10-digit phone numbers (unsigned only, len >= 3; "oh" -> '0' only here)
        if !has_sign {
            if let Some((run, end)) = parse_digit_run(&tokens, &mask, i) {
                push_span(&mut out, &tokens, i, end, &run);
                i = end;
                continue;
            }
        }

        // 9. Ranges / ratios ("five to ten", "one in ten") and height ("five foot six")
        if !has_sign {
            if let Some((val1, end1)) = parse_cardinal(&tokens, &mask, i) {
                if can_continue(&tokens, &mask, end1 - 1, end1) {
                    let mid = tokens[end1].lower.as_str();
                    if matches!(mid, "to" | "in") && can_continue(&tokens, &mask, end1, end1 + 1) {
                        if let Some((val2, end2)) = parse_cardinal(&tokens, &mask, end1 + 1) {
                            let body = format!("{} {mid} {}", format_int(val1), format_int(val2));
                            push_span(&mut out, &tokens, i, end2, &body);
                            i = end2;
                            continue;
                        }
                    }
                    if matches!(mid, "foot" | "feet")
                        && can_continue(&tokens, &mask, end1, end1 + 1)
                    {
                        if let Some((val2, end2)) = parse_cardinal(&tokens, &mask, end1 + 1) {
                            if val2 <= 11 {
                                let body = format!(
                                    "{} {} {}",
                                    format_int(val1),
                                    tokens[end1].core,
                                    format_int(val2)
                                );
                                push_span(&mut out, &tokens, i, end2, &body);
                                i = end2;
                                continue;
                            }
                        }
                    }
                }
            }
        }

        // 10. Cardinals: signed, multi-token, >= 10, or 0..=9 in unit/plural context
        if let Some((val, end)) = parse_cardinal(&tokens, &mask, num_start) {
            let token_count = end - num_start;
            let convert = if has_sign || token_count >= 2 || val >= 10 {
                true
            } else if val == 1 {
                !is_guarded_before_one(&tokens, num_start)
                    && can_continue(&tokens, &mask, end - 1, end)
                    && is_unit_word(&tokens[end].lower)
            } else {
                // val == 0 || (2..=9)
                can_continue(&tokens, &mask, end - 1, end)
                    && is_plural_counted_noun(&tokens[end].lower)
            };
            if convert {
                let body = format!("{sign}{}", format_int(val));
                push_span(&mut out, &tokens, i, end, &body);
                i = end;
                continue;
            }
        }

        push_raw(&mut out, &tokens[i]);
        i += 1;
    }

    out.push_str(trailing_ws);
    out
}
