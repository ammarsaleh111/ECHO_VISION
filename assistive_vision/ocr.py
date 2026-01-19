import importlib.util

import cv2
from PIL import Image


class OCRProcessor:
    def __init__(self, language: str = "eng") -> None:
        self.language = language
        self.available = importlib.util.find_spec("pytesseract") is not None
        self.error_message = None
        if self.available:
            import pytesseract

            self.pytesseract = pytesseract
            try:
                _ = pytesseract.get_tesseract_version()
            except Exception as exc:  # noqa: BLE001 - ensure graceful error reporting
                self.available = False
                self.error_message = f"Tesseract not available: {exc}"
        else:
            self.pytesseract = None
            self.error_message = "pytesseract is not installed."

    def extract_text(self, frame) -> str | None:
        if not self.available:
            return None
        if frame is None:
            return None
        rgb = cv2.cvtColor(frame, cv2.COLOR_BGR2RGB)
        image = Image.fromarray(rgb)
        text = self.pytesseract.image_to_string(image, lang=self.language)
        return text.strip()
