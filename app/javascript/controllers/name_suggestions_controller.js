import { Controller } from "@hotwired/stimulus"
import { plain } from "text_plain"

const SEPARATORS = [",", ";", "\n"] // same as ItemNameSplitter
const LIMIT = 5 // what fits between the field and the keyboard

// Offers the names that complete the one being typed, as rows under the field.
// The names come from the server in a <datalist>, already sorted and without
// repeats (NameSuggestions). It is not linked to the field: inside the Android
// app the system draws a linked one as a menu over the whole screen, with every
// name, before anything is typed. Tapping a row completes the field and stays
// in it; only "Adicionar item" adds.
export default class extends Controller {
  static targets = ["input", "names", "options", "template"]

  show() {
    const names = suggestionsFor(this.inputTarget.value, Array.from(this.namesTarget.options, (option) => option.value))
    this.optionsTarget.replaceChildren(...names.map((name) => this.option(name)))
    this.optionsTarget.hidden = names.length === 0
    if (names.length === 0) return

    this.optionsTarget.scrollIntoView({ block: "nearest" })
    this.inputTarget.scrollIntoView({ block: "nearest" })
  }

  pick({ params: { name } }) {
    this.inputTarget.value = complete(this.inputTarget.value, name)
    this.inputTarget.focus()
    // The other helpers of the field (limit, "já está na lista") follow, and so does this one.
    this.inputTarget.dispatchEvent(new Event("input", { bubbles: true }))
  }

  // A tap on a row must not take the focus, or the keyboard would close and open again.
  keepFocus(event) {
    event.preventDefault()
  }

  // The arrows walk from the field through the rows, as they did in the browser's own list.
  move(event) {
    const stops = [this.inputTarget, ...this.optionsTarget.children]
    const next = stops[stops.indexOf(document.activeElement) + (event.key === "ArrowDown" ? 1 : -1)]
    if (stops.length === 1 || !stops.includes(document.activeElement) || !next) return

    event.preventDefault()
    next.focus()
  }

  option(name) {
    const option = this.templateTarget.content.firstElementChild.cloneNode(true)
    option.dataset.nameSuggestionsNameParam = name
    option.setAttribute("aria-label", `Completar com ${name}`)
    option.querySelector("[data-name]").textContent = name
    return option
  }
}

// The twins of NameSuggestions.forDraft and .complete on the Android side.
export function suggestionsFor(draft, names) {
  const typed = draft.slice(lastSeparator(draft) + 1).trim()
  const key = plain(typed)
  if (key === "") return []
  // The name typed exactly has nothing left to complete; "pao" still offers "Pão".
  return names.filter((name) => plain(name).startsWith(key) && name !== typed).slice(0, LIMIT)
}

export function complete(draft, name) {
  const before = draft.slice(0, lastSeparator(draft) + 1)
  return before + (/[,;]$/.test(before) ? " " : "") + name
}

function lastSeparator(text) {
  return Math.max(...SEPARATORS.map((separator) => text.lastIndexOf(separator)))
}
