# Conduit speech server (clean-room, OpenAI Realtime dialect)

> **2026-12-17 update — primary endpoint is now the Hugging Face speech-to-speech
> docker stack** on docker-net9 `192.168.9.104:8765` (`~/src/speech-to-speech/docker-compose.local.yml`):
> Silero VAD + smart-turn, Parakeet TDT STT (GPU), Qwen3-TTS 1.7B Q4_K_M (GPU),
> a local **echo shim** (`hermes-echo-llm.service`, `192.168.9.5:8790/v1`, returns the
> given text verbatim → exact read-back, zero tokens, ~1.1 s end-to-end) as the LLM.
> (Tried instead: DeepSeek API — worked but paid; Ollama qwen3:4b 12 s/chatty;
> deepseek-llm:7b-chat 36 s & truncated.) Containers need explicit `devices: /dev/nvidia-uvm, /dev/nvidia-uvm-tools,
> /dev/nvidia-caps` after the 2026-12-17 reboot (nvidia hook stopped adding them →
> cuInit 999). Verified: `/speech-server/test` connected, echo response done in ~1.1 s,
> 113 kB PCM16 audio, transcript exact. Caddy `speech.gophernuttz.us` → `.104:8765`.
> The clean-room server below (`hermes-speech-server.service`, host `:8765`)
> stays as a fallback; switch `voice.speech_server.url` to `ws://127.0.0.1:8765/v1/realtime` to use it.

Local voice endpoint for Hermes Conduit (`conduit_push` plugin ≥ 0.290.2).

## What it is

A minimal **read-back** speech server: it listens (Silero VAD + faster-whisper
transcription of 24 kHz PCM16 input audio) and reads text aloud through the
local AllTalk TTS. It has **no language model**: Conduit drives the turns
(`voice.speech_server.drive_turns: true`) or a Classic-voice client sends
text in `response.create`.

Built because the upstream Docker compose (Hugging Face `speech-to-speech`:
llama.cpp + Gemma 4 E4B, parakeet STT, Qwen3-TTS, ~8–10 GB of images) could
not be pulled — the host's Ethernet link was negotiated at 100 Mb/s with
climbing rx_errors (27k → 29k in minutes) and throughput collapsed to
~130–200 KB/s. With that link fixed the compose can still be brought up later:
`~/src/speech-to-speech/docker-compose.local.yml` (pipeline pinned to
docker-net9 `192.168.9.104:8765`, Caddy route `speech.gophernuttz.us`).
For now Caddy points at the host server (`192.168.9.5:8765`).

## Files

| What | Where |
|---|---|
| Server | `~/.hermes/scripts/conduit_speech_server.py` |
| systemd user unit | `~/.config/systemd/user/hermes-speech-server.service` |
| AllTalk TTS helper (used by Hermes TTS provider too) | `~/.hermes/scripts/alltalk_tts.py` |
| Caddy route | `~/docker/caddy2/Caddyfile` → `@speech host speech.gophernuttz.us` → `http://192.168.9.5:8765` |
| Hermes config | `~/.hermes/config.yaml`: `voice.speech_server.url: ws://127.0.0.1:8765/v1/realtime`, `drive_turns: true` |

## Wire protocol (subset implemented)

WS endpoint: `ws://<host>:8765/v1/realtime` (also reachable as
`wss://speech.gophernuttz.us/v1/realtime` via Caddy).

Client → server:
- `session.update` — if any `turn_detection` block has `create_response` not
  `false`, answer with
  `{"type":"error","error":{"code":"realtime_live_unavailable","param":"session.audio.input.turn_detection.create_response", ...}}`
  (that's the read-back refusal the plugin detects and then switches to
  `create_response:false`). Otherwise answer `session.updated` echoing the session.
- `input_audio_buffer.append` `{audio: base64 PCM16 24 kHz mono}` (silence
  must keep arriving for VAD to see the end of an utterance)
- `input_audio_buffer.commit` / `clear`, `conversation.item.create`,
  `response.create` (text in `response.input[*].content[*].text` or
  `response.instructions`), `response.cancel`

Server → client:
- on connect: `session.created {session:{type:realtime, model:null, voice, audio:{input:{format:{type:audio/pcm,rate:24000},turn_detection:null}, output:{...}}}}`
- `input_audio_buffer.speech_started` → `...speech_stopped` → `...committed` →
  `conversation.item.input_audio_transcription.completed {item_id, content_index:0, transcript}`
  (or `...transcription.failed`)
- per `response.create`: `response.created` → `response.output_audio_transcript.delta`
  → chunked `response.output_audio.delta` (base64 PCM16 24 kHz, 0.2 s chunks)
  → `response.output_audio_transcript.done` → `response.output_audio.done` →
  `response.done` (status completed / cancelled / failed; `metadata` echoed on
  `response.created`)

## Verified (2026-12-17)

- `GET http://127.0.0.1:8765/health` → ok
- WS synthetic test: session.created ✓, refusal error for
  `create_response:true` ✓, `session.updated` ✓, `response.create` →
  10 audio chunks / 89 088 bytes PCM16 ✓
- STT: fed AllTalk-synthesized 3.5 s WAV (24 kHz float32 → PCM16) →
  transcript `"Hello Alpha? This is all talk speaking through Hermes."` ✓
- Plugin `/api/plugins/conduit_push/speech-server/test` → `connected:true,
  event:session.created, latency_ms:1, abilities:{voice:"female_01.wav"}`
- `/local-live/status` → `available:true`, `speech_server:{configured:true,
  available:true, url:"ws://127.0.0.1:8765/v1/realtime", drive_turns:true}`
- `https://speech.gophernuttz.us/health` via Caddy → 200

## Operate

```bash
systemctl --user status hermes-speech-server
systemctl --user restart hermes-speech-server
journalctl --user -u hermes-speech-server -f
```

Env knobs: `WHISPER_MODEL` (base; `medium` is cached too), `SPEECH_VOICE`
(AllTalk voice file, default `female_01.wav`), `ALLTALK_URL`.
