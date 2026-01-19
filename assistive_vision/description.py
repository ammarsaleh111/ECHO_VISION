import importlib.util

from PIL import Image


class ImageDescriber:
    def __init__(self, model_name: str = "Salesforce/blip-image-captioning-base") -> None:
        self.model_name = model_name
        self.available = True
        self.error_message = None
        self.device = "cpu"

        transformers_spec = importlib.util.find_spec("transformers")
        torch_spec = importlib.util.find_spec("torch")
        if transformers_spec is None or torch_spec is None:
            self.available = False
            missing = "transformers" if transformers_spec is None else "torch"
            self.error_message = f"{missing} is not installed."
            self.processor = None
            self.model = None
            return

        import torch

        from transformers import BlipForConditionalGeneration, BlipProcessor

        self.processor = None
        self.model = None
        try:
            self.processor = BlipProcessor.from_pretrained(self.model_name)
            self.model = BlipForConditionalGeneration.from_pretrained(self.model_name)
            self.model.to(self.device)
        except Exception as exc:  # noqa: BLE001 - communicate model load issues
            self.available = False
            self.error_message = f"Model failed to load: {exc}"

    def describe(self, frame) -> str | None:
        if not self.available or self.model is None or self.processor is None:
            return None
        if frame is None:
            return None
        rgb = frame[:, :, ::-1]
        image = Image.fromarray(rgb)
        inputs = self.processor(images=image, return_tensors="pt")
        inputs = {key: value.to(self.device) for key, value in inputs.items()}
        output_ids = self.model.generate(**inputs, max_new_tokens=30)
        description = self.processor.decode(output_ids[0], skip_special_tokens=True)
        return description.strip()
