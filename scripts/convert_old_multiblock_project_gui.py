#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Tkinter GUI for convert_old_multiblock_project.py."""

from __future__ import annotations

import queue
import threading
import tkinter as tk
from pathlib import Path
from tkinter import filedialog, messagebox, ttk

from convert_old_multiblock_project import convert_file


class ConverterApp(tk.Tk):
    def __init__(self) -> None:
        super().__init__()
        self.title("MBD2 旧版多方块项目转换器")
        self.geometry("900x620")
        self.minsize(760, 520)

        self.files: list[Path] = []
        self.log_queue: queue.Queue[tuple[str, object | None]] = queue.Queue()
        self.worker: threading.Thread | None = None

        self.force_var = tk.BooleanVar(value=False)
        self.recursive_var = tk.BooleanVar(value=True)
        self.custom_output_var = tk.BooleanVar(value=False)
        self.output_dir_var = tk.StringVar(value="")

        self._build_ui()
        self.after(100, self._drain_log_queue)

    def _build_ui(self) -> None:
        root = ttk.Frame(self, padding=12)
        root.pack(fill=tk.BOTH, expand=True)
        root.columnconfigure(0, weight=1)
        root.rowconfigure(1, weight=1)
        root.rowconfigure(4, weight=1)

        toolbar = ttk.Frame(root)
        toolbar.grid(row=0, column=0, sticky="ew")
        toolbar.columnconfigure(8, weight=1)

        ttk.Button(toolbar, text="添加文件", command=self.add_files).grid(row=0, column=0, padx=(0, 8))
        ttk.Button(toolbar, text="添加目录", command=self.add_directory).grid(row=0, column=1, padx=(0, 8))
        ttk.Checkbutton(toolbar, text="递归扫描", variable=self.recursive_var).grid(row=0, column=2, padx=(0, 14))
        ttk.Button(toolbar, text="移除选中", command=self.remove_selected).grid(row=0, column=3, padx=(0, 8))
        ttk.Button(toolbar, text="清空", command=self.clear_files).grid(row=0, column=4, padx=(0, 14))
        ttk.Checkbutton(toolbar, text="覆盖已有输出", variable=self.force_var).grid(row=0, column=5, padx=(0, 14))
        self.convert_button = ttk.Button(toolbar, text="开始转换", command=self.start_conversion)
        self.convert_button.grid(row=0, column=6, padx=(0, 8))

        file_frame = ttk.LabelFrame(root, text="待转换 .mb 文件")
        file_frame.grid(row=1, column=0, sticky="nsew", pady=(12, 8))
        file_frame.columnconfigure(0, weight=1)
        file_frame.rowconfigure(0, weight=1)

        self.file_list = tk.Listbox(file_frame, activestyle="none", selectmode=tk.EXTENDED)
        self.file_list.grid(row=0, column=0, sticky="nsew")
        file_scroll = ttk.Scrollbar(file_frame, orient=tk.VERTICAL, command=self.file_list.yview)
        file_scroll.grid(row=0, column=1, sticky="ns")
        self.file_list.configure(yscrollcommand=file_scroll.set)

        output_frame = ttk.LabelFrame(root, text="输出")
        output_frame.grid(row=2, column=0, sticky="ew", pady=(0, 8))
        output_frame.columnconfigure(1, weight=1)
        ttk.Checkbutton(
            output_frame,
            text="输出到指定目录",
            variable=self.custom_output_var,
            command=self._update_output_state,
        ).grid(row=0, column=0, sticky="w", padx=(8, 8), pady=8)
        self.output_entry = ttk.Entry(output_frame, textvariable=self.output_dir_var, state=tk.DISABLED)
        self.output_entry.grid(row=0, column=1, sticky="ew", padx=(0, 8), pady=8)
        self.output_button = ttk.Button(output_frame, text="选择目录", command=self.choose_output_dir, state=tk.DISABLED)
        self.output_button.grid(row=0, column=2, padx=(0, 8), pady=8)

        self.progress = ttk.Progressbar(root, mode="determinate")
        self.progress.grid(row=3, column=0, sticky="ew", pady=(0, 8))

        log_frame = ttk.LabelFrame(root, text="日志")
        log_frame.grid(row=4, column=0, sticky="nsew")
        log_frame.columnconfigure(0, weight=1)
        log_frame.rowconfigure(0, weight=1)

        self.log_text = tk.Text(log_frame, height=10, wrap=tk.WORD, state=tk.DISABLED)
        self.log_text.grid(row=0, column=0, sticky="nsew")
        log_scroll = ttk.Scrollbar(log_frame, orient=tk.VERTICAL, command=self.log_text.yview)
        log_scroll.grid(row=0, column=1, sticky="ns")
        self.log_text.configure(yscrollcommand=log_scroll.set)

        self.status_var = tk.StringVar(value="准备就绪")
        ttk.Label(root, textvariable=self.status_var).grid(row=5, column=0, sticky="ew", pady=(8, 0))

    def add_files(self) -> None:
        paths = filedialog.askopenfilenames(
            title="选择旧版 .mb 文件",
            filetypes=[("MBD2 project", "*.mb"), ("All files", "*.*")],
        )
        self._add_paths(Path(path) for path in paths)

    def add_directory(self) -> None:
        directory = filedialog.askdirectory(title="选择包含旧版 .mb 文件的目录")
        if not directory:
            return
        root = Path(directory)
        pattern = "**/*.mb" if self.recursive_var.get() else "*.mb"
        self._add_paths(path for path in root.glob(pattern) if path.is_file())

    def remove_selected(self) -> None:
        selected = set(self.file_list.curselection())
        if not selected:
            return
        self.files = [path for index, path in enumerate(self.files) if index not in selected]
        self._refresh_file_list()

    def clear_files(self) -> None:
        self.files.clear()
        self._refresh_file_list()

    def choose_output_dir(self) -> None:
        directory = filedialog.askdirectory(title="选择输出目录")
        if directory:
            self.output_dir_var.set(directory)

    def start_conversion(self) -> None:
        if self.worker and self.worker.is_alive():
            return
        if not self.files:
            messagebox.showwarning("没有文件", "请先添加要转换的 .mb 文件。")
            return
        output_dir = None
        if self.custom_output_var.get():
            if not self.output_dir_var.get().strip():
                messagebox.showwarning("缺少输出目录", "请先选择输出目录，或取消“输出到指定目录”。")
                return
            output_dir = Path(self.output_dir_var.get()).expanduser()

        self._set_busy(True)
        self.progress.configure(value=0, maximum=len(self.files))
        self._append_log("开始转换...\n")
        self.worker = threading.Thread(
            target=self._convert_worker,
            args=(list(self.files), output_dir, self.force_var.get()),
            daemon=True,
        )
        self.worker.start()

    def _convert_worker(self, files: list[Path], output_dir: Path | None, force: bool) -> None:
        ok = 0
        failed = 0
        for index, input_path in enumerate(files, start=1):
            try:
                output = output_dir / input_path.stem if output_dir else None
                manifest, json_paths = convert_file(input_path, output, force=force)
                ok += 1
                self.log_queue.put(("log", f"[OK] {input_path}\n"))
                self.log_queue.put(("log", f"     manifest: {manifest}\n"))
                for path in json_paths:
                    self.log_queue.put(("log", f"     pattern:  {path}\n"))
            except Exception as exc:
                failed += 1
                self.log_queue.put(("log", f"[失败] {input_path}\n     {exc}\n"))
            self.log_queue.put(("progress", index))
        self.log_queue.put(("done", (ok, failed)))

    def _drain_log_queue(self) -> None:
        try:
            while True:
                kind, payload = self.log_queue.get_nowait()
                if kind == "log":
                    self._append_log(str(payload))
                elif kind == "progress":
                    self.progress.configure(value=int(payload))
                    self.status_var.set(f"已处理 {int(payload)} / {len(self.files)}")
                elif kind == "done":
                    ok, failed = payload  # type: ignore[misc]
                    self._set_busy(False)
                    self._append_log(f"完成：成功 {ok}，失败 {failed}\n")
                    self.status_var.set(f"完成：成功 {ok}，失败 {failed}")
                    if failed:
                        messagebox.showwarning("转换完成", f"成功 {ok} 个，失败 {failed} 个。请查看日志。")
                    else:
                        messagebox.showinfo("转换完成", f"成功转换 {ok} 个文件。")
        except queue.Empty:
            pass
        self.after(100, self._drain_log_queue)

    def _add_paths(self, paths: Iterable[Path]) -> None:
        existing = {path.resolve() for path in self.files}
        added = 0
        for path in paths:
            resolved = path.resolve()
            if resolved.suffix.lower() != ".mb" or resolved in existing:
                continue
            self.files.append(resolved)
            existing.add(resolved)
            added += 1
        self._refresh_file_list()
        if added:
            self.status_var.set(f"已添加 {added} 个文件")

    def _refresh_file_list(self) -> None:
        self.file_list.delete(0, tk.END)
        for path in self.files:
            self.file_list.insert(tk.END, str(path))
        self.status_var.set(f"待转换 {len(self.files)} 个文件")

    def _update_output_state(self) -> None:
        state = tk.NORMAL if self.custom_output_var.get() else tk.DISABLED
        self.output_entry.configure(state=state)
        self.output_button.configure(state=state)

    def _set_busy(self, busy: bool) -> None:
        state = tk.DISABLED if busy else tk.NORMAL
        self.convert_button.configure(state=state)
        self.status_var.set("转换中..." if busy else "准备就绪")

    def _append_log(self, text: str) -> None:
        self.log_text.configure(state=tk.NORMAL)
        self.log_text.insert(tk.END, text)
        self.log_text.see(tk.END)
        self.log_text.configure(state=tk.DISABLED)


def main() -> None:
    app = ConverterApp()
    app.mainloop()


if __name__ == "__main__":
    main()
