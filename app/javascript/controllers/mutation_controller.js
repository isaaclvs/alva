import { Controller } from "@hotwired/stimulus"

const UNKNOWN_RESULT = "Não deu para confirmar se a ação foi concluída. Confira a lista antes de repetir."
const NAME_SEPARATORS = /[,;\n]/ // same as ItemNameSplitter
// A refresh that works takes the failure away, but not before it can be read.
const READING_MS = 5000
// What an Android row says while a mark is on its way (ListScreen's pendingStatus).
const SENDING_MARKED = "Marcado, enviando"
const SENDING_UNMARKED = "Desmarcado, enviando"

// A failed response can mean that the server committed the action and only the
// response was lost, so every failed mutation asks list-refresh to reconcile
// before another submission. Nothing is ever sent again by itself: "Tentar de
// novo" is a tap, only offered where repeating is harmless (adding a name that
// is already on the list changes nothing), and it reconciles first.
export default class extends Controller {
  static targets = ["status", "message", "retry"]

  connect() {
    this.inFlight = new WeakSet()
    this.activeActions = new Set()
    this.pendingActions = new Set()
    this.pendingActionForms = new Map()
    this.sentText = new WeakMap()
    this.handleSubmit = this.handleSubmit.bind(this)
    this.handleSubmitStart = this.handleSubmitStart.bind(this)
    this.handleSubmitEnd = this.handleSubmitEnd.bind(this)
    this.handleResynced = this.handleResynced.bind(this)
    this.handleRefreshed = this.handleRefreshed.bind(this)

    document.addEventListener("submit", this.handleSubmit, true)
    document.addEventListener("turbo:submit-start", this.handleSubmitStart)
    document.addEventListener("turbo:submit-end", this.handleSubmitEnd)
    document.addEventListener("alva:mutation-resynced", this.handleResynced)
    document.addEventListener("list-refresh:success", this.handleRefreshed)
  }

  disconnect() {
    document.removeEventListener("submit", this.handleSubmit, true)
    document.removeEventListener("turbo:submit-start", this.handleSubmitStart)
    document.removeEventListener("turbo:submit-end", this.handleSubmitEnd)
    document.removeEventListener("alva:mutation-resynced", this.handleResynced)
    document.removeEventListener("list-refresh:success", this.handleRefreshed)
    clearTimeout(this.hideTimer)
  }

  handleSubmit(event) {
    const form = event.target
    if (!(form instanceof HTMLFormElement)) return
    if (!this.isTurboMutation(form)) return

    const key = this.actionKey(form)
    if (this.inFlight.has(form) || this.activeActions.has(key)) {
      // The same action is already on its way: a second tap on a slow network
      // is impatience, not a mistake. The row already shows it as sending.
      event.preventDefault()
      event.stopImmediatePropagation()
      return
    }
    const field = this.addField(form)
    if (field) this.sentText.set(form, field.value)
    if (this.pendingActions.has(key)) {
      // An earlier attempt has an unknown outcome; list-refresh has to settle
      // it before another submission is safe. This tap asks for that check, and
      // goes on after it when repeating is harmless.
      event.preventDefault()
      event.stopImmediatePropagation()
      this.showError(form)
      if (this.repeatable(form)) this.repeat(form)
      else this.requestCheck()
      return
    }

    this.inFlight.add(form)
    this.activeActions.add(key)
    form.dataset.mutationInFlight = "true"
    form.dataset.mutationActionKey = key
    this.hideError()
    this.showOptimisticState(form)
  }

  handleSubmitStart(event) {
    const form = event.detail.formSubmission?.formElement
    if (!(form instanceof HTMLFormElement) || !this.isTurboMutation(form)) return

    form.dataset.mutationSubmitting = "true"
    form.querySelectorAll("button, input[type=submit]").forEach((control) => {
      if (control.disabled) return
      control.dataset.mutationWasEnabled = "true"
      control.disabled = true
    })
  }

  handleSubmitEnd(event) {
    const form = event.detail.formSubmission?.formElement
    if (!(form instanceof HTMLFormElement) || !this.isTurboMutation(form)) return

    const key = form.dataset.mutationActionKey || this.actionKey(form)
    this.inFlight.delete(form)
    this.activeActions.delete(key)
    delete form.dataset.mutationInFlight
    delete form.dataset.mutationSubmitting
    form.querySelectorAll('[data-mutation-was-enabled="true"]').forEach((control) => {
      control.disabled = false
      delete control.dataset.mutationWasEnabled
    })

    // A success replaces the row with the server's state; a failure has to
    // take the optimistic mark back before anything else is shown.
    if (event.detail.success) {
      this.forgetOptimisticState(form)
      return
    }
    this.revertOptimisticState(form)

    // A 422 is an application validation response whose form already explains
    // the problem. Other failures leave the submitted values available.
    const status = event.detail.fetchResponse?.statusCode
    // These responses explain a known rejection and may already render their
    // own validation/conflict stream. They do not need uncertain-outcome sync.
    if (status === 422 || status === 409) return

    this.showError(form)

    // Only the list page can reconcile. Elsewhere ("Adicionar tudo de novo" in
    // Compras) nobody would release the action, and repeating it is safe: names
    // already on the list are not added twice.
    if (!document.querySelector('[data-controller~="list-refresh"]')) return

    this.pendingActions.add(key)
    this.pendingActionForms.set(key, form)
    form.dataset.mutationPendingAction = key
    document.dispatchEvent(new CustomEvent("alva:mutation-uncertain", {
      detail: {
        form,
        url: form.action,
        method: this.requestMethod(form),
        submitter: event.detail.formSubmission?.submitter
      }
    }))
  }

  handleResynced(event) {
    const { form, success } = event.detail || {}
    if (!(form instanceof HTMLFormElement)) return

    const key = form.dataset.mutationPendingAction || this.actionKey(form)
    if (!this.pendingActions.has(key) || this.pendingActionForms.get(key) !== form) return
    const repeating = this.repeating?.key === key ? this.repeating.form : null
    if (repeating) this.repeating = null
    if (!success) {
      this.showError(repeating || form)
      return
    }

    this.pendingActions.delete(key)
    this.pendingActionForms.delete(key)
    delete form.dataset.mutationPendingAction
    if (repeating) this.resubmit(repeating)
    else this.handleRefreshed()
  }

  // The list on screen is the server's again, and no earlier action is still
  // waiting for its own check.
  handleRefreshed() {
    if (this.pendingActions.size > 0 || this.statusTarget.hidden) return

    clearTimeout(this.hideTimer)
    const left = this.shownAt + READING_MS - Date.now()
    if (left <= 0) this.hideError()
    else this.hideTimer = setTimeout(() => this.hideError(), left)
  }

  retry() {
    if (this.failedForm) this.repeat(this.failedForm)
  }

  close() {
    this.hideError()
  }

  // Sends the same action again because someone asked to, once the outcome of
  // the earlier attempt is no longer pending.
  repeat(form) {
    const key = this.actionKey(form)
    if (!this.pendingActions.has(key)) return this.resubmit(form)

    this.repeating = { key, form }
    this.retryTarget.disabled = true
    this.requestCheck()
  }

  resubmit(form) {
    const live = this.liveForm(form)
    this.hideError()
    if (live && this.repeatable(live)) live.requestSubmit()
  }

  // The refresh may have replaced the form (a shortcut, the habits). Its
  // successor has the same action and hidden fields; without one, the name is
  // already on the list and there is nothing left to send.
  liveForm(form) {
    if (form.isConnected) return form

    const fields = (candidate) => Array.from(candidate.querySelectorAll("input[type=hidden]:not([name=authenticity_token])"),
      (input) => `${input.name}=${input.value}`).join("&")
    return Array.from(document.forms).find((candidate) => candidate.action === form.action && fields(candidate) === fields(form))
  }

  requestCheck() {
    document.dispatchEvent(new CustomEvent("list-refresh:request", { detail: { reason: "mutation-check", force: true } }))
  }

  // The tap gets an answer before the server gives one, mirroring the native
  // row's pendingStatus: the check goes straight to the state just asked for,
  // the row dims, and the change is announced as "sending".
  showOptimisticState(form) {
    const row = this.rowFor(form)
    const toggle = this.toggleFor(form)
    if (!row || !toggle) return

    toggle.dataset.mutationServerPressed = toggle.getAttribute("aria-pressed") || "false"
    const pressed = toggle.getAttribute("aria-pressed") !== "true"
    toggle.setAttribute("aria-pressed", String(pressed))
    row.dataset.mutationInFlight = "true"
    row.setAttribute("aria-busy", "true")
    this.announce(pressed ? SENDING_MARKED : SENDING_UNMARKED)
  }

  revertOptimisticState(form) {
    const toggle = this.toggleFor(form)
    if (!toggle) return

    if (toggle.dataset.mutationServerPressed) {
      toggle.setAttribute("aria-pressed", toggle.dataset.mutationServerPressed)
    }
    this.forgetOptimisticState(form)
  }

  // The row is about to be replaced by the server's own markup, so the
  // optimistic attributes only have to stop applying: the settled look and
  // the confirmation come from that response.
  forgetOptimisticState(form) {
    delete this.toggleFor(form)?.dataset.mutationServerPressed
    const row = this.rowFor(form)
    if (!row) return
    delete row.dataset.mutationInFlight
    row.removeAttribute("aria-busy")
    this.announce("")
  }

  // Outside the row: an aria-busy row hides its own live regions.
  announce(message) {
    const progress = document.getElementById("mutation_progress")
    if (progress) progress.textContent = message
  }

  // Only the toggle itself is optimistic; the row's other forms (swipe to
  // remove) keep their own handling.
  rowFor(form) {
    return this.toggleFor(form) ? form.closest("li") : null
  }

  toggleFor(form) {
    return form.querySelector("button[aria-pressed]")
  }

  actionKey(form) {
    return `${this.requestMethod(form)} ${new URL(form.action, window.location.href).pathname}`
  }

  requestMethod(form) {
    return (form.querySelector('input[name="_method"]')?.value || form.method).toUpperCase()
  }

  isTurboMutation(form) {
    if (!["POST", "PUT", "PATCH", "DELETE"].includes(this.requestMethod(form))) return false
    return !form.closest('[data-turbo="false"]')
  }

  addField(form) {
    return form.id === "list_item_form" ? form.querySelector("input[type=text]") : null
  }

  // Repeating an add sends what the field holds, so it has to be the same text.
  repeatable(form) {
    const field = this.addField(form)
    return field ? field.value === this.sentText.get(form) : form.hasAttribute("data-mutation-repeatable")
  }

  // What may not have happened, never that it did not: the outcome is unknown.
  errorFor(form) {
    if (form.dataset.mutationError) return form.dataset.mutationError

    if (this.addField(form)) {
      const names = (this.sentText.get(form) || "").split(NAME_SEPARATORS).map((name) => name.trim()).filter(Boolean)
      const what = names.length === 1 ? `${names[0]} foi salvo` : "os itens foram salvos"
      return `Não deu para confirmar se ${what}. ${this.repeatable(form) ? "O texto continua no campo." : "Confira a lista."}`
    }

    const name = this.toggleFor(form)?.querySelector(".shopping-name")?.textContent
    return name ? `Não deu para confirmar a marcação de ${name}. Confira a lista.` : UNKNOWN_RESULT
  }

  showError(form) {
    clearTimeout(this.hideTimer)
    this.failedForm = form
    this.shownAt = Date.now()
    this.messageTarget.textContent = this.errorFor(form)
    this.retryTarget.hidden = !this.repeatable(form)
    this.retryTarget.disabled = false
    this.statusTarget.hidden = false
  }

  hideError() {
    clearTimeout(this.hideTimer)
    this.failedForm = null
    this.statusTarget.hidden = true
  }
}
