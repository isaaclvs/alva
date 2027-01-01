import { Controller } from "@hotwired/stimulus"
import { plain } from "text_plain"

const NOTHING_FOUND = "Nenhum item encontrado."
const ALL_TAKEN = "Tudo pego. Toque em Compra feita para fechar."

// Controls stay outside broadcast fragments. Reapply local filters whenever
// Turbo replaces the list, without replacing the search field or its focus.
//
// On the normal list, search and "Só pendentes" are always visible and the
// header shortcut focuses the field. In the shopping checklist (see
// shopping_controller.js) the shortcut unfolds the search, and the bought rows
// stay out of the way until "Mostrar comprados". Both of those choices live on
// this element (data-search-open, data-bought-shown), out of the reach of
// broadcasts, and CSS reads them too.
export default class extends Controller {
  static targets = ["panel", "query", "pending", "clear", "empty", "toggle", "bought"]

  connect() {
    this.observer = new MutationObserver(() => this.apply())
    this.observer.observe(this.element, { childList: true, subtree: true })
    this.apply()
  }

  disconnect() {
    this.observer.disconnect()
  }

  get shopping() {
    return document.documentElement.dataset.shoppingMode === "on"
  }

  get pendingOnly() {
    return this.shopping ? !this.element.hasAttribute("data-bought-shown") : this.pendingTarget.checked
  }

  apply() {
    const query = plain(this.queryTarget.value)
    const rows = this.element.querySelectorAll(".shopping-category li[data-search-name]")
    const allTaken = rows.length > 0 && Array.from(rows).every((row) => row.dataset.purchased === "true")
    // An aisle whose rows were all bought keeps its "tudo pego" heading while
    // there is still something to take in another one.
    const keepAisles = this.shopping && !query && !allTaken
    let visible = 0
    this.element.querySelectorAll(".shopping-category").forEach((category) => {
      let matches = 0
      category.querySelectorAll("li[data-search-name]").forEach((row) => {
        row.hidden = !row.dataset.searchName.includes(query) || (this.pendingOnly && row.dataset.purchased === "true")
        if (!row.hidden) matches += 1
      })
      category.hidden = matches === 0 && !keepAisles
      visible += matches
    })
    this.clearTarget.hidden = !this.queryTarget.value
    this.boughtTargets.forEach((button) => {
      this.write(button, this.pendingOnly ? `Mostrar comprados (${button.dataset.count})` : "Ocultar comprados")
    })
    this.showEmpty({ query, visible, allTaken })
  }

  // One empty message at a time: while shopping, an empty list speaks for
  // itself (list_items/_list) unless a search is what found nothing.
  showEmpty({ query, visible, allTaken }) {
    this.write(this.emptyTarget, this.shopping && !query && allTaken ? ALL_TAKEN : NOTHING_FOUND)
    const filtering = query || (this.pendingOnly && (allTaken || !this.shopping))
    this.emptyTarget.hidden = visible > 0 || !filtering
    const listEmpty = this.element.querySelector(".list-empty")
    if (listEmpty) listEmpty.hidden = this.shopping && !!query
  }

  // Writing the same text would be one more change for the observer, forever.
  write(element, text) {
    if (element.textContent !== text) element.textContent = text
  }

  toggle() {
    if (this.shopping && this.element.hasAttribute("data-search-open")) return this.fold()

    this.element.toggleAttribute("data-search-open", this.shopping)
    this.toggleTarget.setAttribute("aria-expanded", "true")
    this.queryTarget.focus()
  }

  // A folded search never filters: nothing on screen would say why rows are missing.
  fold() {
    this.queryTarget.value = ""
    this.element.removeAttribute("data-search-open")
    this.toggleTarget.setAttribute("aria-expanded", "false")
    this.apply()
  }

  toggleBought() {
    this.element.toggleAttribute("data-bought-shown")
    this.apply()
  }

  clear() {
    this.queryTarget.value = ""
    this.apply()
    this.queryTarget.focus()
  }

  // The keyboard that opens under the search leaves a short window, where the
  // whole screen scrolls (application.css): the field goes to the top so the
  // room left is for the results. With the header pinned nothing moves.
  keepSearchInView() {
    if (document.activeElement === this.queryTarget) this.panelTarget.scrollIntoView({ block: "start" })
  }

  // Entering and leaving the checklist both start clean.
  reset() {
    this.queryTarget.value = ""
    this.pendingTarget.checked = false
    this.element.removeAttribute("data-search-open")
    this.element.removeAttribute("data-bought-shown")
    this.toggleTarget.setAttribute("aria-expanded", String(!this.shopping))
    this.apply()
  }
}
