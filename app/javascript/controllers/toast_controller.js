import { Controller } from "@hotwired/stimulus"

// Removes the toast after a few seconds. A new toast replaces the previous one
// (the #toast container is updated), which disconnects this controller and
// cancels its timer. "Desfazer" is the only way back from a removal, so the
// time does not run while the mouse is over the toast or the keyboard is on it.
//
// The keyboard can be on "Desfazer" when the toast goes (the tap of Enter
// replaces it, or a new toast does). The focus would drop to the page, so it
// goes to `focus`, the control the action brought back, when there is one.
const FOCUS_FRAMES = 30

export default class extends Controller {
  static values = { delay: { type: Number, default: 5000 }, focus: String }

  connect() {
    this.hold = this.hold.bind(this)
    this.start = this.start.bind(this)
    this.release = this.release.bind(this)
    this.submit = this.submit.bind(this)
    this.keyboardHere = false
    this.submitting = false
    this.element.addEventListener("pointerenter", this.hold)
    this.element.addEventListener("focusin", this.hold)
    this.element.addEventListener("pointerleave", this.start)
    this.element.addEventListener("focusout", this.release)
    this.element.addEventListener("submit", this.submit)
    this.start()
  }

  disconnect() {
    clearTimeout(this.timeout)
    this.element.removeEventListener("pointerenter", this.hold)
    this.element.removeEventListener("focusin", this.hold)
    this.element.removeEventListener("pointerleave", this.start)
    this.element.removeEventListener("focusout", this.release)
    this.element.removeEventListener("submit", this.submit)
    if (this.keyboardHere) this.giveFocusBack()
  }

  // A finger never hovers: its tap must not keep the toast on screen.
  hold(event) {
    if (event.type === "pointerenter" ? event.pointerType !== "mouse" : !event.target.matches(":focus-visible")) return
    if (event.type === "focusin") this.keyboardHere = true
    clearTimeout(this.timeout)
  }

  // "Desfazer" was pressed: Turbo disables the button while it sends, which
  // already takes the focus off it, so the keyboard is remembered from here.
  submit() {
    this.submitting = true
    this.keyboardHere = document.activeElement?.matches(":focus-visible") && this.element.contains(document.activeElement)
  }

  // The keyboard left, unless the toast itself is what went away with its focus.
  release() {
    this.start()
    if (this.submitting) return
    setTimeout(() => { if (this.element.isConnected) this.keyboardHere = false })
  }

  start() {
    clearTimeout(this.timeout)
    this.timeout = setTimeout(() => this.element.remove(), this.delayValue)
  }

  // The list comes in the same response and may still be rendering: look for
  // the control for a moment, and give up the moment the focus is anywhere else.
  giveFocusBack(frames = FOCUS_FRAMES) {
    if (!this.focusValue) return
    const selector = this.focusValue
    const look = (left) => {
      if (document.activeElement !== document.body) return
      const control = document.querySelector(selector)
      if (control?.checkVisibility()) return control.focus({ preventScroll: true })
      if (left > 0) requestAnimationFrame(() => look(left - 1))
    }
    requestAnimationFrame(() => look(frames))
  }
}
