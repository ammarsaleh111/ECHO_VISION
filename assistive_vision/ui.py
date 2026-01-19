import threading
import tkinter as tk
from tkinter import ttk

import cv2
from PIL import Image, ImageTk

from assistive_vision.camera import Camera
from assistive_vision.description import ImageDescriber
from assistive_vision.ocr import OCRProcessor
from assistive_vision.tts import Speaker


class AssistiveVisionApp:
    def __init__(self, root: tk.Tk) -> None:
        self.root = root
        self.root.title("Assistive Vision")
        self.root.configure(bg="black")
        self.root.geometry("980x720")

        self.camera = Camera()
        self.camera.open()
        self.speaker = Speaker(volume=1.0)
        self.ocr = OCRProcessor()
        self.describer = ImageDescriber()
        self.captured_frame = None
        self.current_frame = None

        self._build_ui()
        self._update_camera_frame()
        self.speaker.speak("Camera started. Ready for capture.")

    def _build_ui(self) -> None:
        main_frame = tk.Frame(self.root, bg="black")
        main_frame.pack(fill=tk.BOTH, expand=True, padx=16, pady=16)

        self.video_label = tk.Label(main_frame, bg="black")
        self.video_label.pack(side=tk.TOP, fill=tk.BOTH, expand=True)

        controls_frame = tk.Frame(main_frame, bg="black")
        controls_frame.pack(side=tk.TOP, fill=tk.X, pady=12)

        button_style = {
            "font": ("Arial", 16, "bold"),
            "bg": "#1f1f1f",
            "fg": "white",
            "activebackground": "#444444",
            "activeforeground": "white",
            "height": 2,
            "width": 12,
        }

        capture_button = tk.Button(
            controls_frame, text="Capture", command=self.capture_image, **button_style
        )
        capture_button.pack(side=tk.LEFT, padx=10)

        ocr_button = tk.Button(controls_frame, text="OCR", command=self.run_ocr, **button_style)
        ocr_button.pack(side=tk.LEFT, padx=10)

        describe_button = tk.Button(
            controls_frame, text="Describe", command=self.run_description, **button_style
        )
        describe_button.pack(side=tk.LEFT, padx=10)

        volume_label = tk.Label(
            controls_frame, text="Volume", font=("Arial", 14, "bold"), bg="black", fg="white"
        )
        volume_label.pack(side=tk.LEFT, padx=(30, 8))

        self.volume_scale = ttk.Scale(
            controls_frame, from_=0, to=100, orient=tk.HORIZONTAL, command=self.update_volume
        )
        self.volume_scale.set(100)
        self.volume_scale.pack(side=tk.LEFT, fill=tk.X, expand=True)

        output_frame = tk.Frame(main_frame, bg="black")
        output_frame.pack(side=tk.BOTTOM, fill=tk.BOTH, expand=False, pady=12)

        output_label = tk.Label(
            output_frame,
            text="Output",
            font=("Arial", 16, "bold"),
            bg="black",
            fg="white",
        )
        output_label.pack(anchor="w")

        self.output_text = tk.Text(
            output_frame,
            height=8,
            font=("Arial", 14),
            bg="#111111",
            fg="white",
            wrap=tk.WORD,
        )
        self.output_text.pack(fill=tk.BOTH, expand=True)

    def update_volume(self, value: str) -> None:
        volume = float(value) / 100
        self.speaker.set_volume(volume)

    def _set_output(self, message: str) -> None:
        self.output_text.delete("1.0", tk.END)
        self.output_text.insert(tk.END, message)

    def _update_camera_frame(self) -> None:
        frame = self.camera.read_frame()
        if frame is not None:
            self.current_frame = frame
            rgb = cv2.cvtColor(frame, cv2.COLOR_BGR2RGB)
            image = Image.fromarray(rgb)
            image = image.resize((900, 450))
            tk_image = ImageTk.PhotoImage(image)
            self.video_label.configure(image=tk_image)
            self.video_label.image = tk_image
        self.root.after(30, self._update_camera_frame)

    def capture_image(self) -> None:
        self.speaker.speak("Capture button pressed.")
        if self.current_frame is None:
            self.speaker.speak("Camera frame unavailable.")
            return
        self.captured_frame = self.current_frame.copy()
        self._set_output("Image captured.")
        self.speaker.speak("Image captured.")

    def run_ocr(self) -> None:
        self.speaker.speak("OCR button pressed.")
        if self.captured_frame is None:
            self.speaker.speak("Please capture an image first.")
            self._set_output("Please capture an image first.")
            return

        def _task() -> None:
            if not self.ocr.available:
                message = self.ocr.error_message or "OCR is unavailable."
                self._set_output(message)
                self.speaker.speak(message)
                return
            self._set_output("Running OCR...")
            text = self.ocr.extract_text(self.captured_frame)
            if not text:
                self._set_output("No readable text detected.")
                self.speaker.speak("No readable text detected.")
                return
            self._set_output(text)
            self.speaker.speak(f"Detected text: {text}")

        threading.Thread(target=_task, daemon=True).start()

    def run_description(self) -> None:
        self.speaker.speak("Describe button pressed.")
        if self.captured_frame is None:
            self.speaker.speak("Please capture an image first.")
            self._set_output("Please capture an image first.")
            return

        def _task() -> None:
            if not self.describer.available:
                message = self.describer.error_message or "Description model unavailable."
                self._set_output(message)
                self.speaker.speak(message)
                return
            self._set_output("Generating description...")
            description = self.describer.describe(self.captured_frame)
            if not description:
                self._set_output("No description generated.")
                self.speaker.speak("No description generated.")
                return
            self._set_output(description)
            self.speaker.speak(description)

        threading.Thread(target=_task, daemon=True).start()

    def on_close(self) -> None:
        self.camera.release()
        self.root.destroy()
