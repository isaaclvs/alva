import { Controller } from "@hotwired/stimulus"

// Removes the toast after a few seconds. A new toast replaces the previous one
// (the #toast container is updated), which disconnects this controller and
// cancels its timer. "Desfazer" is the only way back from a removal, so the
// time does not run while the mouse is over the toast or the keyboard is on it.
export default class extends Controller {
  static values = { delay: { type: Number, default: 5000 } }

  connect() {
    this.hold = this.hold.bind(this)
    this.start = this.start.bind(this)
    this.element.addEventListener("pointerenter", this.hold)
    this.element.addEventListener("focusin", this.hold)
    this.element.addEventListener("pointerleave", this.start)
    this.element.addEventListener("focusout", this.start)
    this.start()
  }

  disconnect() {
    clearTimeout(this.timeout)
    this.element.removeEventListener("pointerenter", this.hold)
    this.element.removeEventListener("focusin", this.hold)
    this.element.removeEventListener("pointerleave", this.start)
    this.element.removeEventListener("focusout", this.start)
  }

  // A finger never hovers: its tap must not keep the toast on screen.
  hold(event) {
    if (event.type === "pointerenter" ? event.pointerType !== "mouse" : !event.target.matches(":focus-visible")) return
    clearTimeout(this.timeout)
  }

  start() {
    clearTimeout(this.timeout)
    this.timeout = setTimeout(() => this.element.remove(), this.delayValue)
  }
}
