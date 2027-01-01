import { Controller } from "@hotwired/stimulus"

// The "⋯" menu is a <details>, which the browser only closes from its own
// button. Like the native app's menu, it also closes with Escape, a tap outside
// and when Tab takes the focus out. That outside tap only closes the menu: the list
// is right behind it, and it must not tick an item on the way out.
export default class extends Controller {
  static targets = ["button"]

  connect() {
    this.handleKeydown = this.handleKeydown.bind(this)
    this.handleClick = this.handleClick.bind(this)
    document.addEventListener("keydown", this.handleKeydown)
    document.addEventListener("click", this.handleClick, true)
  }

  disconnect() {
    document.removeEventListener("keydown", this.handleKeydown)
    document.removeEventListener("click", this.handleClick, true)
  }

  handleKeydown(event) {
    if (!this.element.open) return
    if (event.key === "Tab") return this.closeIfLeft()
    if (event.key !== "Escape") return

    this.element.open = false
    this.buttonTarget.focus()
  }

  handleClick(event) {
    if (!this.element.open || this.element.contains(event.target)) return
    event.preventDefault()
    event.stopPropagation()
    this.element.open = false
  }

  // Only Tab, not any change of focus: the app also moves it by itself (the add
  // field, when its screen shows), and that must not close a menu just opened.
  // The timer runs once the browser has moved the focus.
  closeIfLeft() {
    setTimeout(() => { if (!this.element.contains(document.activeElement)) this.element.open = false })
  }
}
