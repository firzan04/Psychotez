#!/usr/bin/env python3
"""Writes a tiny GGUF model with random weights, for testing the llama.cpp bridge.

It knows single bytes only and writes nonsense, but loading, chat formatting, grammars, streaming and
cancelling all work as with a real model. Needs: pip install gguf numpy
Usage: make_tiny_model.py app/src/androidTest/assets/tiny-random.gguf
"""
import sys

import gguf
import numpy as np

EMBED, HEADS, LAYERS, FF, CONTEXT = 32, 4, 2, 64, 512

tokens = [b"<unk>", b"<s>", b"</s>"] + [f"<0x{b:02X}>".encode() for b in range(256)]
tokens += [bytes([b]) for b in range(33, 127)] + ["\u2581".encode()]
kind = gguf.TokenType
types = [kind.UNKNOWN, kind.CONTROL, kind.CONTROL] + [kind.BYTE] * 256 + [kind.NORMAL] * 95

writer = gguf.GGUFWriter(sys.argv[1], "llama")
writer.add_name("tiny-random")
writer.add_context_length(CONTEXT)
writer.add_embedding_length(EMBED)
writer.add_block_count(LAYERS)
writer.add_feed_forward_length(FF)
writer.add_head_count(HEADS)
writer.add_head_count_kv(HEADS)
writer.add_layer_norm_rms_eps(1e-5)
writer.add_rope_dimension_count(EMBED // HEADS)
writer.add_vocab_size(len(tokens))
writer.add_tokenizer_model("llama")
writer.add_token_list(tokens)
writer.add_token_scores([0.0] * len(tokens))
writer.add_token_types(types)
writer.add_bos_token_id(1)
writer.add_eos_token_id(2)
writer.add_unk_token_id(0)
writer.add_chat_template("{% for m in messages %}<|im_start|>{{ m.role }}\n{{ m.content }}<|im_end|>\n{% endfor %}<|im_start|>assistant\n")

rng = np.random.default_rng(42)


def tensor(name, *shape):
    writer.add_tensor(name, rng.normal(0, 0.05, shape).astype(np.float32))


tensor("token_embd.weight", len(tokens), EMBED)
for layer in range(LAYERS):
    at = f"blk.{layer}."
    writer.add_tensor(at + "attn_norm.weight", np.ones(EMBED, np.float32))
    writer.add_tensor(at + "ffn_norm.weight", np.ones(EMBED, np.float32))
    for name in ("attn_q", "attn_k", "attn_v", "attn_output"):
        tensor(at + name + ".weight", EMBED, EMBED)
    tensor(at + "ffn_gate.weight", FF, EMBED)
    tensor(at + "ffn_up.weight", FF, EMBED)
    tensor(at + "ffn_down.weight", EMBED, FF)
writer.add_tensor("output_norm.weight", np.ones(EMBED, np.float32))
tensor("output.weight", len(tokens), EMBED)

writer.write_header_to_file()
writer.write_kv_data_to_file()
writer.write_tensors_to_file()
writer.close()
