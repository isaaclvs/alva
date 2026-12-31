import { Controller } from "@hotwired/stimulus"

// Device-local feedback: retain only the three newest additions, and show each
// one only while its item is on the live list, which is on this same page and
// follows the other devices. The row is hidden, not removed, so undoing
// "Compra feita" or a removal brings it back.
export default class extends Controller {
  static targets = ["item"]

  connect() {
    this.observer = new MutationObserver(() => this.sync())
    this.observer.observe(document.getElementById("list_screen"), { childList: true, subtree: true })
  }

  disconnect() {
    this.observer.disconnect()
  }

  itemTargetConnected() {
    this.itemTargets.slice(3).forEach(item => item.remove())
    this.sync()
  }

  sync() {
    this.itemTargets.forEach((item) => {
      item.hidden = !document.getElementById(item.id.replace("recent_", ""))
    })
  }
}
