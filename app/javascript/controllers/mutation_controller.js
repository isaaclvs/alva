import { Controller } from "@hotwired/stimulus"

const REQUEST_ERROR = "Falha ao salvar. Conferindo a lista antes de liberar outra tentativa."
const RETRY_ERROR = "Falha ao salvar. Confira a conexão e tente novamente."
const RESYNCED_ERROR = "A lista foi atualizada. Confira o estado antes de tentar novamente."
const RESYNC_FAILED_ERROR = "Não foi possível confirmar o resultado. Atualize a lista antes de tentar novamente."
const WAIT_ERROR = "Aguarde a resposta antes de tentar novamente."
// What an Android row says while a mark is on its way (ListScreen's pendingStatus).
const SENDING_MARKED = "Marcado, enviando"
const SENDING_UNMARKED = "Desmarcado, enviando"

// A failed response can mean that the server committed the action and only the
// response was lost, so every failed mutation asks list-refresh to reconcile
// before another submission.
export default class extends Controller {
  connect() {
    this.inFlight = new WeakSet()
    this.activeActions = new Set()
    this.pendingActions = new Set()
    this.pendingActionForms = new Map()
    this.handleSubmit = this.handleSubmit.bind(this)
    this.handleSubmitStart = this.handleSubmitStart.bind(this)
    this.handleSubmitEnd = this.handleSubmitEnd.bind(this)
    this.handleResynced = this.handleResynced.bind(this)

    document.addEventListener("submit", this.handleSubmit, true)
    document.addEventListener("turbo:submit-start", this.handleSubmitStart)
    document.addEventListener("turbo:submit-end", this.handleSubmitEnd)
    document.addEventListener("alva:mutation-resynced", this.handleResynced)
  }

  disconnect() {
    document.removeEventListener("submit", this.handleSubmit, true)
    document.removeEventListener("turbo:submit-start", this.handleSubmitStart)
    document.removeEventListener("turbo:submit-end", this.handleSubmitEnd)
    document.removeEventListener("alva:mutation-resynced", this.handleResynced)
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
    if (this.pendingActions.has(key)) {
      // An earlier attempt has an unknown outcome; list-refresh has to settle
      // it before another submission is safe.
      event.preventDefault()
      event.stopImmediatePropagation()
      this.showError(form, WAIT_ERROR)
      return
    }

    this.inFlight.add(form)
    this.activeActions.add(key)
    form.dataset.mutationInFlight = "true"
    form.dataset.mutationActionKey = key
    this.clearError(form)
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

    // Only the list page can reconcile. Elsewhere ("Adicionar tudo de novo" in
    // Compras) nobody would release the action, and repeating it is safe: names
    // already on the list are not added twice.
    if (!document.querySelector('[data-controller~="list-refresh"]')) {
      this.showError(form, RETRY_ERROR)
      return
    }

    this.showError(form, REQUEST_ERROR)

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
    if (!success) {
      this.showError(form, RESYNC_FAILED_ERROR)
      return
    }

    this.pendingActions.delete(key)
    this.pendingActionForms.delete(key)
    delete form.dataset.mutationPendingAction
    this.showError(form, RESYNCED_ERROR)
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

  showError(_form, message) {
    const status = document.getElementById("mutation_status")
    if (!status) return
    status.textContent = message
    status.hidden = false
  }

  clearError(form) {
    const status = document.getElementById("mutation_status")
    if (status) status.hidden = true
  }
}
