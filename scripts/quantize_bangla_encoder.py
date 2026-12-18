"""Create the measured Bengali Zipformer encoder-INT8 candidate locally.

Uses no speech data. Install onnx==1.18.0 and onnxruntime==1.23.2.
The result is an experimental conversion, not a Humming model download.
"""
import argparse
import hashlib
from pathlib import Path
import shutil

SOURCE = {
    "encoder.onnx": "779f2412d6fa56f76be9fe71349cdf3edd10434ae9b1fc5e49834fb904320516",
    "decoder.onnx": "fc03e8ca154593b95748198a56de115d4e6048d97c41692f93dfefb05f3693b4",
    "joiner.onnx": "1df7319f4f9c36d7130cacaf629e1d52e904070e7a14bca9d4f209edeb162da6",
    "tokens.txt": "6f3a4d64d7da07e7dd7f3fd679e07607be3ec149d1b807726dbb8bbcc80a9fe1",
}


def digest(path):
    with path.open("rb") as file:
        return hashlib.file_digest(file, "sha256").hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path, help="extracted official sherpa Bengali Zipformer model")
    parser.add_argument("output", type=Path, help="new output directory; existing directories are not overwritten")
    args = parser.parse_args()
    for filename, expected in SOURCE.items():
        if digest(args.source / filename) != expected:
            raise ValueError(f"Wrong source model blob: {filename}")
    from onnxruntime.quantization import QuantType, quantize_dynamic

    args.output.mkdir()
    for filename in SOURCE:
        if filename != "encoder.onnx":
            shutil.copyfile(args.source / filename, args.output / filename)
    quantize_dynamic(
        str(args.source / "encoder.onnx"), str(args.output / "encoder.onnx"),
        weight_type=QuantType.QInt8, per_channel=True, op_types_to_quantize=["MatMul"],
    )
    for filename in SOURCE:
        path = args.output / filename
        print(f"{digest(path)}  {path.stat().st_size}  {filename}")


if __name__ == "__main__":
    main()
