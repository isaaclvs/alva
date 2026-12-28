import { Controller } from "@hotwired/stimulus"

// The answer to an add brings the form back empty. On a slow network the next
// name is often already being typed by then, and "Comprar de novo" answers with
// the same empty form while the field may hold a draft. So the live form, with
// its keyboard and cursor, stays whenever the field no longer holds exactly
// what this form sent.
export default class extends Controller {
  static targets = ["input"]

  connect() {
    this.submitStarted = this.submitStarted.bind(this)
    this.submitEnded = this.submitEnded.bind(this)
    this.beforeRender = this.beforeRender.bind(this)
    this.element.addEventListener("turbo:submit-start", this.submitStarted)
    this.element.addEventListener("turbo:submit-end", this.submitEnded)
    document.addEventListener("turbo:before-stream-render", this.beforeRender)
  }

  disconnect() {
    this.element.removeEventListener("turbo:submit-start", this.submitStarted)
    this.element.removeEventListener("turbo:submit-end", this.submitEnded)
    document.removeEventListener("turbo:before-stream-render", this.beforeRender)
  }

  submitStarted() {
    this.sent = this.inputTarget.value
  }

  // What failed to go is a draft again: a shortcut must not clear it.
  submitEnded(event) {
    if (!event.detail.success) this.sent = null
  }

  beforeRender(event) {
    const stream = event.target
    if (stream.action !== "replace" || stream.target !== this.element.id) return

    const render = event.detail.render
    // Turbo waits for a repaint before rendering, and typing goes on meanwhile:
    // decide at the last moment.
    event.detail.render = async (streamElement) => {
      const replace = streamElement.performAction
      Object.defineProperty(streamElement, "performAction", {
        configurable: true,
        value: () => this.hasDraft ? this.keepDraft(streamElement) : replace.call(streamElement)
      })
      try {
        await render(streamElement)
      } finally {
        delete streamElement.performAction
      }
    }
  }

  get hasDraft() {
    const value = this.inputTarget.value
    return value.trim() !== "" && value !== this.sent
  }

  // Everything around the field still comes from the server: the names it
  // suggests and the error, if there is one.
  keepDraft(streamElement) {
    const incoming = streamElement.templateContent
    const suggestions = incoming.querySelector("datalist")
    if (suggestions) this.element.querySelector("datalist")?.replaceWith(suggestions)

    this.element.querySelector("[role=alert]")?.remove()
    const error = incoming.querySelector("[role=alert]")
    if (error) this.element.append(error)
    else this.keepRest(incoming)
    this.sent = null
  }

  // Names past the limit of one add come back in the answer's field. They go
  // before what was typed meanwhile, unless that text still has them.
  keepRest(incoming) {
    const rest = incoming.querySelector("[data-add-draft-target=input]")?.value
    const draft = this.inputTarget.value
    if (rest && !draft.startsWith(this.sent)) this.inputTarget.value = `${rest}, ${draft}`
  }
}
