"""Optional. Regenerate bundled voice prompts using piper-tts 1.3 and en_US-ljspeech-medium."""
import sys
import wave
from pathlib import Path

from piper import PiperVoice

OUTPUT = Path(__file__).resolve().parents[1] / 'app/src/main/res/raw'
LINES = {
    "note": "What should I write down?",
    "task": "What should I add to your list?",
    "saved_note": "Note saved.",
    "saved_task": "Added to your list.",
    "choice": "Say take a note, or add a task.",
    "nothing": "I didn't catch that.",
    "cancelled": "Cancelled.",
}

if __name__ == "__main__":
    voice = PiperVoice.load(sys.argv[1])
    OUTPUT.mkdir(parents=True, exist_ok=True)
    for name, text in LINES.items():
        with wave.open(str(OUTPUT / f"{name}.wav"), "wb") as file:
            voice.synthesize_wav(text, file)
