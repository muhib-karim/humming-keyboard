//! Trie + BK-Tree fuzzy autocorrect engine with optimal string alignment (Damerau-Levenshtein)
//! distance and frequency-weighted ranking.

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Suggestion {
    pub word: String,
    pub distance: u32,
    pub freq: u32,
}

#[derive(Default)]
struct TrieNode {
    children: Vec<(u8, usize)>,
    word_idx: Option<usize>,
}

struct BkNode {
    word_idx: usize,
    children: Vec<(u32, usize)>,
}

pub struct AutocorrectEngine {
    words: Vec<String>,
    freqs: Vec<u32>,
    trie: Vec<TrieNode>,
    bk_nodes: Vec<BkNode>,
}

impl AutocorrectEngine {
    pub fn from_lexicon(lexicon: &str) -> Self {
        let mut engine = Self {
            words: Vec::new(),
            freqs: Vec::new(),
            trie: vec![TrieNode::default()],
            bk_nodes: Vec::new(),
        };
        for line in lexicon.lines() {
            let t = line.trim();
            if t.is_empty() {
                continue;
            }
            let (word, freq) = match t.split_once('\t') {
                Some((w, f)) => (w.trim(), f.trim().parse::<u32>().unwrap_or(1)),
                None => (t, 1),
            };
            if !word.is_empty() {
                engine.insert(&word.to_ascii_lowercase(), freq);
            }
        }
        engine
    }

    pub fn insert(&mut self, word: &str, freq: u32) {
        if word.is_empty() {
            return;
        }
        // Insert into Trie first (deduplicating words)
        let mut cur = 0usize;
        for &b in word.as_bytes() {
            let next = self.trie[cur]
                .children
                .iter()
                .find(|&&(ch, _)| ch == b)
                .map(|&(_, idx)| idx);
            cur = match next {
                Some(idx) => idx,
                None => {
                    let new_idx = self.trie.len();
                    self.trie.push(TrieNode::default());
                    self.trie[cur].children.push((b, new_idx));
                    new_idx
                }
            };
        }
        if let Some(existing) = self.trie[cur].word_idx {
            self.freqs[existing] = self.freqs[existing].max(freq);
            return;
        }

        let word_idx = self.words.len();
        self.words.push(word.to_string());
        self.freqs.push(freq);
        self.trie[cur].word_idx = Some(word_idx);

        // Insert into BK-Tree
        if self.bk_nodes.is_empty() {
            self.bk_nodes.push(BkNode {
                word_idx,
                children: Vec::new(),
            });
            return;
        }
        let mut bk_cur = 0usize;
        loop {
            let d = damerau_levenshtein(word, &self.words[self.bk_nodes[bk_cur].word_idx]);
            if d == 0 {
                break;
            }
            let next = self.bk_nodes[bk_cur]
                .children
                .iter()
                .find(|&&(edge_d, _)| edge_d == d)
                .map(|&(_, child)| child);
            match next {
                Some(child) => bk_cur = child,
                None => {
                    let new_bk = self.bk_nodes.len();
                    self.bk_nodes.push(BkNode {
                        word_idx,
                        children: Vec::new(),
                    });
                    self.bk_nodes[bk_cur].children.push((d, new_bk));
                    break;
                }
            }
        }
    }

    pub fn len(&self) -> usize {
        self.words.len()
    }

    pub fn is_empty(&self) -> bool {
        self.words.is_empty()
    }

    pub fn contains_exact(&self, word: &str) -> bool {
        let mut cur = 0usize;
        for &b in word.as_bytes() {
            let lb = b.to_ascii_lowercase();
            match self.trie[cur].children.iter().find(|&&(ch, _)| ch == lb) {
                Some(&(_, idx)) => cur = idx,
                None => return false,
            }
        }
        self.trie[cur].word_idx.is_some()
    }

    /// Fast O(P + K) Trie prefix completions sorted by frequency descending.
    pub fn complete_prefix(&self, prefix: &str, limit: usize) -> Vec<Suggestion> {
        let mut cur = 0usize;
        for &b in prefix.as_bytes() {
            let lb = b.to_ascii_lowercase();
            match self.trie[cur].children.iter().find(|&&(ch, _)| ch == lb) {
                Some(&(_, idx)) => cur = idx,
                None => return Vec::new(),
            }
        }
        let mut results = Vec::new();
        let mut stack = vec![cur];
        while let Some(node_idx) = stack.pop() {
            let node = &self.trie[node_idx];
            if let Some(wi) = node.word_idx {
                results.push(Suggestion {
                    word: self.words[wi].clone(),
                    distance: 0,
                    freq: self.freqs[wi],
                });
            }
            for &(_, child) in &node.children {
                stack.push(child);
            }
        }
        results.sort_by(|a, b| b.freq.cmp(&a.freq).then_with(|| a.word.cmp(&b.word)));
        if limit > 0 && results.len() > limit {
            results.truncate(limit);
        }
        results
    }

    /// Fuzzy lookup using BK-Tree triangle inequality pruning + Damerau-Levenshtein distance.
    pub fn suggest(&self, query: &str, max_dist: u32, limit: usize) -> Vec<Suggestion> {
        if query.is_empty() || self.bk_nodes.is_empty() {
            return Vec::new();
        }
        let q = query.to_ascii_lowercase();
        let max_d = max_dist.min(3);
        let mut hits: Vec<(usize, u32)> = Vec::new();
        let mut stack = vec![0usize];

        while let Some(node_idx) = stack.pop() {
            let node = &self.bk_nodes[node_idx];
            let cand = &self.words[node.word_idx];
            let d = damerau_levenshtein(&q, cand);
            if d <= max_d {
                hits.push((node.word_idx, d));
            }
            let lo = d.saturating_sub(max_d);
            let hi = d + max_d;
            for &(edge_d, child) in &node.children {
                if edge_d >= lo && edge_d <= hi {
                    stack.push(child);
                }
            }
        }

        hits.sort_by(|&(ai, ad), &(bi, bd)| {
            ad.cmp(&bd)
                .then_with(|| self.freqs[bi].cmp(&self.freqs[ai]))
                .then_with(|| self.words[ai].cmp(&self.words[bi]))
        });
        if limit > 0 && hits.len() > limit {
            hits.truncate(limit);
        }
        hits.into_iter()
            .map(|(wi, d)| Suggestion {
                word: self.words[wi].clone(),
                distance: d,
                freq: self.freqs[wi],
            })
            .collect()
    }
}

/// Optimal String Alignment (Damerau-Levenshtein with adjacent transpositions).
/// Fast stack-allocated path for typical keyboard words (<= 64 bytes).
pub fn damerau_levenshtein(a: &str, b: &str) -> u32 {
    let ab = a.as_bytes();
    let bb = b.as_bytes();
    let m = ab.len();
    let n = bb.len();
    if m == 0 {
        return n as u32;
    }
    if n == 0 {
        return m as u32;
    }
    if m <= 63 && n <= 63 {
        let mut prev2 = [0u16; 64];
        let mut prev1 = [0u16; 64];
        let mut curr = [0u16; 64];
        for (j, slot) in prev1.iter_mut().enumerate().take(n + 1) {
            *slot = j as u16;
        }
        for i in 1..=m {
            curr[0] = i as u16;
            let ai = ab[i - 1];
            for j in 1..=n {
                let cost = u16::from(ai != bb[j - 1]);
                let mut best = (prev1[j] + 1).min(curr[j - 1] + 1).min(prev1[j - 1] + cost);
                if i > 1 && j > 1 && ai == bb[j - 2] && ab[i - 2] == bb[j - 1] {
                    best = best.min(prev2[j - 2] + 1);
                }
                curr[j] = best;
            }
            prev2[..=n].copy_from_slice(&prev1[..=n]);
            prev1[..=n].copy_from_slice(&curr[..=n]);
        }
        return prev1[n] as u32;
    }

    let mut prev2 = vec![0u32; n + 1];
    let mut prev1: Vec<u32> = (0..=n as u32).collect();
    let mut curr = vec![0u32; n + 1];
    for i in 1..=m {
        curr[0] = i as u32;
        let ai = ab[i - 1];
        for j in 1..=n {
            let cost = u32::from(ai != bb[j - 1]);
            let mut best = (prev1[j] + 1).min(curr[j - 1] + 1).min(prev1[j - 1] + cost);
            if i > 1 && j > 1 && ai == bb[j - 2] && ab[i - 2] == bb[j - 1] {
                best = best.min(prev2[j - 2] + 1);
            }
            curr[j] = best;
        }
        prev2.copy_from_slice(&prev1);
        prev1.copy_from_slice(&curr);
    }
    prev1[n]
}
