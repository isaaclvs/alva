import { Controller } from "@hotwired/stimulus"

// In a short window (application.css) the whole screen scrolls and the list
// does not; in a tall one the list scrolls under its pinned header. The window
// flips between the two when the keyboard opens under a field or the phone
// turns, and the scroller that stops scrolling throws its offset away. The
// offset is carried over to the other one, so the row being read (or edited)
// stays where it was instead of the list going back to its top.
const SHORT_WINDOW = "(max-height: 37.5em)"

export default class extends Controller {
  connect() {
    this.short = matchMedia(SHORT_WINDOW).matches
    // Keyed by element: a refreshed #list_items is a new element, at its top.
    this.offsets = new WeakMap()
    this.remember = (event) => this.offsets.set(event.target, event.target.scrollTop)
    this.element.addEventListener("scroll", this.remember, { capture: true, passive: true })
  }

  disconnect() {
    this.element.removeEventListener("scroll", this.remember, { capture: true })
  }

  // Runs on resize. The offset comes from the scroll events: by now the
  // scroller that stopped scrolling already reads zero.
  follow() {
    const short = matchMedia(SHORT_WINDOW).matches
    if (short === this.short) return

    this.short = short
    if (this.element.hidden) return

    const list = document.getElementById("list_items")
    const [from, to] = short ? [list, this.element] : [this.element, list]
    const offset = this.offsets.get(from) || 0
    const headerHeight = list.getBoundingClientRect().top - this.element.getBoundingClientRect().top + this.element.scrollTop
    to.scrollTop = offset > 0 ? Math.max(0, offset + (short ? headerHeight : -headerHeight)) : 0
    this.offsets.set(to, to.scrollTop)

    const focused = document.activeElement
    if (list.contains(focused)) focused.scrollIntoView({ block: "nearest" })
  }
}
