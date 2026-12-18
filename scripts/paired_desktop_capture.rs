//! Benchmark adapter: exact repository audio filters, std-only PCM transport.
#![allow(dead_code)]
use std::io::{self, Read, Write};

mod stt {
    pub const SAMPLE_RATE: u32 = 16000;
}
mod baseline {
    include!("baseline_capture.rs");
    pub fn capture(pcm: &[f32]) -> Vec<f32> {
        let mut down = Down16::new(48000);
        let mut out = Vec::new();
        for chunk in pcm.chunks(480) {
            down.push(chunk, &mut out, usize::MAX);
        }
        out
    }
}
#[path = "current_dsp.rs"]
mod current;
#[path = "common_vad.rs"]
mod vad;
fn main() {
    let mode = std::env::args().nth(1).expect("usage: prep upsample|baseline|current|has-speech");
    let mut bytes = Vec::new();
    io::stdin().read_to_end(&mut bytes).unwrap();
    assert_eq!(bytes.len() % 4, 0);
    let pcm: Vec<_> = bytes.chunks_exact(4).map(|b| f32::from_le_bytes(b.try_into().unwrap())).collect();
    let out = match mode.as_str() {
        "upsample" => current::resample_sinc(&pcm, 16000, 48000),
        "baseline" => baseline::capture(&pcm),
        "current" => {
            let mut down = current::SincResampler::new(48000, 16000);
            let mut out = Vec::new();
            for chunk in pcm.chunks(480) {
                down.push(chunk, &mut out, usize::MAX);
            }
            down.finish(&mut out, usize::MAX);
            current::condition_16k_speech(&out, false)
        }
        "has-speech" => {
            print!("{}", !vad::speech_ranges(&pcm, stt::SAMPLE_RATE, &vad::VadConfig::default()).is_empty());
            return;
        }
        _ => panic!("unknown benchmark mode"),
    };
    let mut stdout = io::BufWriter::new(io::stdout());
    for value in out {
        stdout.write_all(&value.to_le_bytes()).unwrap();
    }
}
