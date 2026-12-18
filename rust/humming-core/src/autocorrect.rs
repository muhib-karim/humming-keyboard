//! Trie + BK-Tree fuzzy autocorrect engine with Damerau-Levenshtein distance and frequency ranking.

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Suggestion { pub word: String, pub distance: u32, pub freq: u32 }

#[derive(Default)]
struct TrieNode { children: Vec<(u8, usize)>, word_idx: Option<usize> }
struct BkNode { word_idx: usize, children: Vec<(u32, usize)> }

pub struct AutocorrectEngine {
    words: Vec<String>,
    freqs: Vec<u32>,
    trie: Vec<TrieNode>,
    bk_nodes: Vec<BkNode>,
}

impl AutocorrectEngine {
    pub fn from_lexicon(lexicon: &str) -> Self {
        let mut engine = Self { words: Vec::new(), freqs: Vec::new(), trie: vec![TrieNode::default()], bk_nodes: Vec::new() };
        for line in lexicon.lines().map(str::trim).filter(|l| !l.is_empty()) {
            let (word, freq) = match line.split_once('\t') {
                Some((w, f)) => (w.trim(), f.trim().parse::<u32>().unwrap_or(1)),
                None => (line, 1),
            };
            if !word.is_empty() { engine.insert(&word.to_ascii_lowercase(), freq); }
        }
        engine
    }

    pub fn insert(&mut self, word: &str, freq: u32) {
        if word.is_empty() { return; }
        let mut cur = 0usize;
        for &b in word.as_bytes() {
            match self.trie[cur].children.binary_search_by_key(&b, |&(ch, _)| ch) {
                Ok(pos) => cur = self.trie[cur].children[pos].1,
                Err(pos) => {
                    let new_idx = self.trie.len();
                    self.trie.push(TrieNode::default());
                    self.trie[cur].children.insert(pos, (b, new_idx));
                    cur = new_idx;
                }
            }
        }
        if let Some(existing) = self.trie[cur].word_idx {
            self.freqs[existing] = self.freqs[existing].max(freq);
            return;
        }
        let word_idx = self.words.len();
        self.words.push(word.to_string());
        self.freqs.push(freq);
        self.trie[cur].word_idx = Some(word_idx);
        if self.bk_nodes.is_empty() {
            self.bk_nodes.push(BkNode { word_idx, children: Vec::new() });
            return;
        }
        let mut bk_cur = 0usize;
        loop {
            let d = damerau_levenshtein(word, &self.words[self.bk_nodes[bk_cur].word_idx]);
            if d == 0 { break; }
            match self.bk_nodes[bk_cur].children.iter().find(|&&(ed, _)| ed == d) {
                Some(&(_, child)) => bk_cur = child,
                None => {
                    let new_bk = self.bk_nodes.len();
                    self.bk_nodes.push(BkNode { word_idx, children: Vec::new() });
                    self.bk_nodes[bk_cur].children.push((d, new_bk));
                    break;
                }
            }
        }
    }

    pub fn len(&self) -> usize { self.words.len() }
    pub fn is_empty(&self) -> bool { self.words.is_empty() }

    fn walk_trie(&self, s: &str) -> Option<usize> {
        let mut cur = 0usize;
        for &b in s.as_bytes() {
            let ch = &self.trie[cur].children;
            cur = ch[ch.binary_search_by_key(&b.to_ascii_lowercase(), |&(c, _)| c).ok()?].1;
        }
        Some(cur)
    }

    pub fn contains_exact(&self, word: &str) -> bool {
        self.walk_trie(word).is_some_and(|idx| self.trie[idx].word_idx.is_some())
    }

    /// Fast O(P + K) Trie prefix completions sorted by frequency descending.
    pub fn complete_prefix(&self, prefix: &str, limit: usize) -> Vec<Suggestion> {
        let Some(cur) = self.walk_trie(prefix) else { return Vec::new() };
        let (mut results, mut stack) = (Vec::new(), vec![cur]);
        while let Some(node_idx) = stack.pop() {
            let node = &self.trie[node_idx];
            if let Some(wi) = node.word_idx {
                results.push(Suggestion { word: self.words[wi].clone(), distance: 0, freq: self.freqs[wi] });
            }
            stack.extend(node.children.iter().map(|&(_, c)| c));
        }
        results.sort_by(|a, b| b.freq.cmp(&a.freq).then_with(|| a.word.cmp(&b.word)));
        if limit > 0 { results.truncate(limit); }
        results
    }

    /// Fuzzy lookup using BK-Tree triangle inequality pruning + Damerau-Levenshtein distance.
    pub fn suggest(&self, query: &str, max_dist: u32, limit: usize) -> Vec<Suggestion> {
        if query.is_empty() || self.bk_nodes.is_empty() { return Vec::new(); }
        let (q, max_d) = (query.to_ascii_lowercase(), max_dist.min(3));
        let (mut hits, mut stack) = (Vec::new(), vec![0usize]);
        while let Some(node_idx) = stack.pop() {
            let node = &self.bk_nodes[node_idx];
            let d = damerau_levenshtein(&q, &self.words[node.word_idx]);
            if d <= max_d { hits.push((node.word_idx, d)); }
            let (lo, hi) = (d.saturating_sub(max_d), d + max_d);
            stack.extend(node.children.iter().filter(|&&(ed, _)| ed >= lo && ed <= hi).map(|&(_, c)| c));
        }
        hits.sort_by(|&(ai, ad), &(bi, bd)| {
            ad.cmp(&bd).then_with(|| self.freqs[bi].cmp(&self.freqs[ai])).then_with(|| self.words[ai].cmp(&self.words[bi]))
        });
        if limit > 0 { hits.truncate(limit); }
        hits.into_iter().map(|(wi, d)| Suggestion { word: self.words[wi].clone(), distance: d, freq: self.freqs[wi] }).collect()
    }
}

macro_rules! osa_dp {
    ($rows:expr, $ab:expr, $bb:expr, $m:expr, $n:expr, $ty:ty) => {{
        let (mut r0, mut r1, mut r2) = (0usize, 1usize, 2usize);
        for i in 1..=$m {
            $rows[r2][0] = i as $ty;
            let ai = $ab[i - 1];
            for j in 1..=$n {
                let mut best = ($rows[r1][j] + 1).min($rows[r2][j - 1] + 1).min($rows[r1][j - 1] + <$ty>::from(ai != $bb[j - 1]));
                if i > 1 && j > 1 && ai == $bb[j - 2] && $ab[i - 2] == $bb[j - 1] {
                    best = best.min($rows[r0][j - 2] + 1);
                }
                $rows[r2][j] = best;
            }
            (r0, r1, r2) = (r1, r2, r0);
        }
        $rows[r1][$n] as u32
    }};
}

/// Optimal String Alignment (Damerau-Levenshtein with adjacent transpositions).
pub fn damerau_levenshtein(a: &str, b: &str) -> u32 {
    let (ab, bb) = (a.as_bytes(), b.as_bytes());
    let (m, n) = (ab.len(), bb.len());
    if m == 0 { return n as u32; }
    if n == 0 { return m as u32; }
    if m <= 63 && n <= 63 {
        let mut rows = [[0u16; 64]; 3];
        for (j, slot) in rows[1].iter_mut().enumerate().take(n + 1) { *slot = j as u16; }
        osa_dp!(rows, ab, bb, m, n, u16)
    } else {
        let mut rows = [vec![0u32; n + 1], (0..=n as u32).collect(), vec![0u32; n + 1]];
        osa_dp!(rows, ab, bb, m, n, u32)
    }
}
