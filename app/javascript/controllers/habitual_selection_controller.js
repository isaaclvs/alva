import { Controller } from "@hotwired/stimulus"

// Which of the two ways to add habits stands out: the checked ones, with their
// count, once something is checked; all of them otherwise. The list is replaced
// by broadcasts while the checkboxes survive (data-turbo-permanent), so the
// buttons are synced on every change of the panel too.
export default class extends Controller {
  static targets = ["selected", "all"]

  connect() {
    this.observer = new MutationObserver(() => this.sync())
    this.observer.observe(this.element, { childList: true, subtree: true })
    this.sync()
  }

  disconnect() {
    this.observer.disconnect()
  }

  sync() {
    if (!this.hasSelectedTarget || !this.hasAllTarget) return

    const count = this.element.querySelectorAll('input[name="habitual_item_ids[]"]:checked').length
    const label = count === 0 ? "Adicionar selecionados" : `Adicionar ${count} ${count === 1 ? "selecionado" : "selecionados"}`
    // Writing the same text would be a change of the panel too, and loop.
    if (this.selectedTarget.textContent !== label) this.selectedTarget.textContent = label
    this.selectedTarget.toggleAttribute("data-primary", count > 0)
    this.allTarget.toggleAttribute("data-primary", count === 0)
  }
}
