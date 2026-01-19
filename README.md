# Assistive Vision Application

A Python desktop application for visually impaired users that provides a live camera feed, OCR, image descriptions, and audio feedback.

## Features
- Live camera preview with OpenCV.
- Capture, OCR, and Describe buttons with audio feedback.
- Text-to-speech via `pyttsx3`.
- OCR via `pytesseract`.
- Image descriptions via the BLIP image captioning model.

## Setup

1. Install Python 3.9+.
2. Install dependencies:
   ```bash
   pip install -r requirements.txt
   ```
3. Ensure Tesseract OCR is installed and available on your PATH.
4. Run the app:
   ```bash
   python main.py
   ```

## Notes
- The BLIP model will download on first run.
- If OCR or description models are missing, the app will announce the issue and continue running.
