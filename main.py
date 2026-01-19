import tkinter as tk

from assistive_vision.ui import AssistiveVisionApp


def main() -> None:
    root = tk.Tk()
    app = AssistiveVisionApp(root)
    root.protocol("WM_DELETE_WINDOW", app.on_close)
    root.mainloop()


if __name__ == "__main__":
    main()
