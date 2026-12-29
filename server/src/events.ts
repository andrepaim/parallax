import type { ServerResponse } from "node:http";

export class Events {
  private listeners = new Map<ServerResponse, () => boolean>();

  open(res: ServerResponse, valid: () => boolean) {
    res.writeHead(200, { "Content-Type": "text/event-stream", "X-Accel-Buffering": "no" });
    res.write("retry: 2000\n\ndata: \n\n");
    this.listeners.set(res, valid);
    const timer = setInterval(() => this.send(res, valid, ": still here\n\n"), 20000);
    res.once("close", () => {
      clearInterval(timer);
      this.listeners.delete(res);
    });
  }
  private send(res: ServerResponse, valid: () => boolean, text?: string) {
    if (!valid() || res.writableNeedDrain) {
      this.listeners.delete(res);
      res.end();
    } else if (text) res.write(text);
  }
  changed(id?: string) {
    for (const [res, valid] of this.listeners) this.send(res, valid, id ? "data: " + id + "\n\n" : undefined);
  }
  close() {
    for (const res of this.listeners.keys()) res.end();
    this.listeners.clear();
  }
}
