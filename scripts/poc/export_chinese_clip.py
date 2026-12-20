"""Export the official Chinese-CLIP RN50 encoders for the debug Android PoC."""
import argparse
import shutil
from pathlib import Path

import numpy as np
import onnx
import onnxruntime as ort
import torch
import torch.nn.functional as F
from cn_clip.clip import load_from_name, tokenize
from cn_clip.clip.bert_tokenizer import default_vocab


class ImageEncoder(torch.nn.Module):
    def __init__(self, model):
        super().__init__()
        self.model = model

    def forward(self, image):
        return F.normalize(self.model.encode_image(image), dim=-1)


class TextEncoder(torch.nn.Module):
    def __init__(self, model):
        super().__init__()
        self.model = model

    def forward(self, tokens):
        return F.normalize(self.model.encode_text(tokens), dim=-1)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    checkpoint = args.output.parent / 'chinese-clip-weights' / 'clip_cn_rn50.pt'
    if not checkpoint.is_file():
        raise FileNotFoundError('Download and verify the official checkpoint first')
    model, _ = load_from_name(str(checkpoint), device='cpu', vision_model_name='RN50',
                              text_model_name='RBT3-chinese', input_resolution=224)
    model.eval()
    shutil.copyfile(default_vocab(), args.output / 'vocab.txt')
    tokens = tokenize('山间的河流')
    image = torch.randn(1, 3, 224, 224)
    for encoder, value, input_name, filename in [
        (ImageEncoder(model), image, 'image', 'image.onnx'),
        (TextEncoder(model), tokens, 'tokens', 'text.onnx'),
    ]:
        path = args.output / filename
        encoder.eval()
        with torch.no_grad():
            expected = encoder(value).numpy()
            torch.onnx.export(encoder, value, str(path), input_names=[input_name],
                              output_names=['embedding'], opset_version=17, dynamo=False)
        onnx.checker.check_model(str(path))
        session = ort.InferenceSession(str(path), providers=['CPUExecutionProvider'])
        actual = session.run(None, {input_name: value.numpy()})[0]
        if actual.shape != (1, 1024) or not np.allclose(actual, expected, atol=1e-4, rtol=1e-3):
            raise ValueError(f'{filename} output mismatch: shape={actual.shape}, max_error={np.max(np.abs(actual - expected))}, '
                             f'finite={np.isfinite(actual).all()}, cosine={np.sum(actual * expected)}')
        print(filename, path.stat().st_size, 'max error', np.max(np.abs(actual - expected)), flush=True)
    (args.output / 'rn50-fp32-v1.ready').write_text('OFA-Sys/chinese-clip-rn50\n', encoding='utf-8')


if __name__ == '__main__':
    main()
