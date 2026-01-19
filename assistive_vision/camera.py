import cv2


class Camera:
    def __init__(self, device_index: int = 0, width: int | None = None, height: int | None = None) -> None:
        self.device_index = device_index
        self.width = width
        self.height = height
        self.capture = None

    def open(self) -> None:
        self.capture = cv2.VideoCapture(self.device_index)
        if self.width is not None:
            self.capture.set(cv2.CAP_PROP_FRAME_WIDTH, self.width)
        if self.height is not None:
            self.capture.set(cv2.CAP_PROP_FRAME_HEIGHT, self.height)

    def read_frame(self):
        if self.capture is None:
            return None
        ok, frame = self.capture.read()
        if not ok:
            return None
        return frame

    def release(self) -> None:
        if self.capture is not None:
            self.capture.release()
            self.capture = None
