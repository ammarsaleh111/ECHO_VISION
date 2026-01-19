import threading

import pyttsx3


class Speaker:
    def __init__(self, volume: float = 1.0) -> None:
        self.engine = pyttsx3.init()
        self._lock = threading.Lock()
        self.set_volume(volume)

    def set_volume(self, volume: float) -> None:
        volume = max(0.0, min(1.0, volume))
        self.engine.setProperty("volume", volume)

    def speak(self, message: str) -> None:
        if not message:
            return

        def _run() -> None:
            with self._lock:
                self.engine.say(message)
                self.engine.runAndWait()

        thread = threading.Thread(target=_run, daemon=True)
        thread.start()
