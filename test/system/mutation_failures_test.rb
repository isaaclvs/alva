require "application_system_test_case"

class MutationFailuresTest < ApplicationSystemTestCase
  ADD_ERROR = "Não deu para confirmar se Banana foi salvo. O texto continua no campo."
  MARK_ERROR = "Não deu para confirmar a marcação de Leite. Confira a lista."
  UNKNOWN_RESULT = "Não deu para confirmar se a ação foi concluída. Confira a lista antes de repetir."

  test "network failure keeps add text and Tentar de novo sends it" do
    visit root_path
    fill_in "Item", with: "Banana"
    make_next_request_fail(:network)

    click_button "Adicionar item"

    assert_error ADD_ERROR
    assert_field "Item", with: "Banana"
    assert_no_selector "#list_items li", text: "Banana", visible: :all
    assert_equal 1, page.evaluate_script("window.__mutationAttempts")

    click_button "Tentar de novo"

    assert_selector "#list_items li", text: "Banana", visible: :all
    assert_field "Item", with: ""
    assert_no_error
  end

  test "server error keeps add text and the button can be tapped again" do
    visit root_path
    fill_in "Item", with: "Banana"
    make_next_request_fail(:server)

    click_button "Adicionar item"

    assert_error ADD_ERROR
    assert_field "Item", with: "Banana"
    assert_no_selector "#list_items li", text: "Banana", visible: :all

    click_button "Adicionar item"

    assert_selector "#list_items li", text: "Banana", visible: :all
    assert_field "Item", with: ""
    assert_no_error
  end

  test "an add whose answer was lost is not sent again by itself, and repeating it adds nothing" do
    visit root_path
    fill_in "Item", with: "Banana"
    make_next_request_fail(:after_response)

    click_button "Adicionar item"

    assert_error ADD_ERROR
    assert_resynced
    assert_equal 1, page.evaluate_script("window.__mutationAttempts")
    click_button "Tentar de novo"

    assert_text "Banana já está na lista"
    assert_equal 1, ListItem.where(name: "Banana").count
  end

  test "the typed name is shown as text, and several names are not spelled out" do
    visit root_path
    fill_in "Item", with: "<b>Banana</b>"
    make_next_request_fail(:network)
    click_button "Adicionar item"
    assert_error "Não deu para confirmar se <b>Banana</b> foi salvo. O texto continua no campo."
    assert_no_selector "#mutation_status b"

    click_button "Fechar"
    assert_no_error
    assert_field "Item", with: "<b>Banana</b>"

    fill_in "Item", with: "Banana, Arroz"
    make_next_request_fail(:network)
    click_button "Adicionar item"
    assert_error "Não deu para confirmar se os itens foram salvos. O texto continua no campo."
  end

  test "a shortcut that failed does not claim to be in the field" do
    trip = households(:home).shopping_trips.create!(finished_at: 1.day.ago)
    list_items(:detergent).update!(shopping_trip: trip)
    visit root_path
    make_next_request_fail(:network)
    within("#buy_again") { click_button "Detergente" }

    assert_error "Não deu para confirmar se Detergente foi salvo. Confira a lista."
    assert_resynced
    click_button "Tentar de novo"
    assert_text "Detergente adicionado"
  end

  test "one error card at a time, clear of the header and the footer, gone once the list is back" do
    visit_list
    click_button "Iniciar compras"
    go_offline

    click_button "Leite"

    assert_error MARK_ERROR
    assert_no_button "Tentar de novo"
    # The refresh that followed failed as well; its own card waits behind this one.
    assert_selector "#list_refresh_status:not([hidden])", visible: :all
    assert_no_selector "#list_refresh_status"
    assert_selector "#{row(:milk)} button[aria-pressed=false]"
    boxes = page.evaluate_script(<<~JS)
      (() => {
        const rect = (selector) => document.querySelector(selector).getBoundingClientRect()
        return { card: rect("#mutation_status").bottom, header: rect(".list-screen-header").top,
                 footer: rect("#list_finish").bottom, viewport: window.innerHeight }
      })()
    JS
    assert_operator boxes["card"], :<=, boxes["header"]
    assert_in_delta boxes["viewport"], boxes["footer"], 1

    # A tap while the outcome is unknown sends nothing: it checks the list again.
    click_button "Leite"
    assert_error MARK_ERROR
    assert_equal 1, page.evaluate_script("window.__mutationAttempts")

    page.execute_script("window.__reachable = true; window.dispatchEvent(new Event('online'))")
    using_wait_time(8) { assert_no_error }
    assert_no_selector "#list_refresh_status"
    assert_equal 1, page.evaluate_script("window.__mutationAttempts")
    assert_not list_items(:milk).reload.purchased?

    click_button "Leite"
    assert_no_button "Leite"
  end

  test "closing the error leaves the way to refresh the list" do
    visit_list
    go_offline
    click_button "Leite"
    assert_error MARK_ERROR

    click_button "Fechar"
    assert_no_error
    assert_text "Não foi possível atualizar a lista"
    page.execute_script("window.__reachable = true")
    click_button "Tentar novamente"
    assert_no_selector "#list_refresh_status"
  end

  test "submit control stays disabled while its request is in flight" do
    visit root_path
    fill_in "Item", with: "Banana"
    make_next_request_fail(:network, request_delay: 1000)

    click_button "Adicionar item"

    assert_selector "#list_item_form button[disabled]"
    assert_error ADD_ERROR
  end

  test "failed correction keeps the edited name and category and can be retried" do
    visit_list
    click_on "Editar Leite"
    fill_in "Nome", with: "Leite de aveia"
    select "Hortifruti", from: "Categoria"
    make_next_request_fail(:network)

    click_button "Salvar"

    assert_error UNKNOWN_RESULT
    assert_no_button "Tentar de novo"
    assert_resynced
    assert_field "Nome", with: "Leite de aveia"
    assert_select "Categoria", selected: "Hortifruti"

    click_button "Salvar"

    within "#category_#{categories(:produce).id}" do
      assert_text "Leite de aveia"
    end
  end

  test "validation response stays visible and does not request an uncertain resync" do
    households(:home).list_items.create!(name: "Banana")
    visit_list
    click_on "Editar Banana"
    fill_in "Nome", with: "Leite"
    page.execute_script("window.__uncertainMutationEvents = 0; document.addEventListener('alva:mutation-uncertain', () => window.__uncertainMutationEvents++)")

    click_button "Salvar"

    assert_text "Leite já está na lista"
    assert_field "Nome", with: "Leite"
    assert_equal 0, page.evaluate_script("window.__uncertainMutationEvents")
  end

  test "GET and explicitly non-Turbo forms are ignored" do
    visit_list

    assert_equal [ false, false ], page.evaluate_script(<<~JS)
      [
        ["get", null],
        ["post", "false"]
      ].map(([method, turbo]) => {
        const form = document.createElement("form")
        form.method = method
        if (turbo) form.dataset.turbo = turbo
        const button = document.createElement("button")
        button.type = "submit"
        form.append(button)
        document.body.append(form)
        const submit = new Event("submit", { bubbles: true, cancelable: true })
        form.dispatchEvent(submit)
        const start = new CustomEvent("turbo:submit-start", {
          detail: { formSubmission: { formElement: form } }
        })
        document.dispatchEvent(start)
        const disabled = button.disabled
        form.remove()
        return disabled
      })
    JS
  end

  test "Tentar de novo sends nothing until the list can be checked" do
    visit root_path
    fill_in "Item", with: "Banana"
    go_offline

    click_button "Adicionar item"
    assert_error ADD_ERROR
    assert_selector "#list_refresh_status:not([hidden])", visible: :all, text: "Não foi possível"

    click_button "Tentar de novo"
    assert_button "Tentar de novo", disabled: false
    assert_error ADD_ERROR
    assert_equal 1, page.evaluate_script("window.__mutationAttempts")

    page.execute_script("window.__reachable = true")
    click_button "Tentar de novo"

    assert_selector "#list_items li", text: "Banana", visible: :all
    assert_equal 2, page.evaluate_script("window.__mutationAttempts")
    assert_field "Item", with: ""
    assert_no_error
  end

  test "resync timeout keeps the mutation gated until the list answers" do
    visit root_path
    fill_in "Item", with: "Banana"
    make_mutation_and_resync_timeout

    click_button "Adicionar item"

    assert_error ADD_ERROR
    assert_selector "#list_refresh_status:not([hidden])", visible: :all, text: "Não foi possível"
    assert_no_selector "#list_items li", text: "Banana", visible: :all
    click_button "Adicionar item"

    assert_selector "#list_items li", text: "Banana", visible: :all
  end

  test "lost toggle response does not replay and a fresh click is a new action" do
    visit_list
    make_next_request_fail(:after_response)

    click_button "Leite"

    assert_selector "##{dom_id(list_items(:milk))} .line-through", text: "Leite"
    assert_error MARK_ERROR
    assert_resynced
    assert_equal 1, page.evaluate_script("window.__mutationAttempts")

    click_button "Leite"

    assert_no_selector "##{dom_id(list_items(:milk))} .line-through", text: "Leite"
    assert_equal 2, page.evaluate_script("window.__mutationAttempts")
  end

  test "remove failure keeps the item available and a retry removes it" do
    visit_list
    click_link "Editar Leite"
    make_next_request_fail(:network)

    click_button "Remover Leite"

    assert_error UNKNOWN_RESULT
    assert_no_button "Tentar de novo"
    assert_resynced
    # The resync keeps the open correction form, so the retry is right there.
    assert_selector "##{dom_id(list_items(:milk))} input[value=Leite]"

    click_button "Remover Leite"

    assert_no_selector "#list_items", text: "Leite"
  end

  test "finish and undo failures require retry and keep the list state current" do
    visit_list
    click_button "Leite"
    make_next_request_fail(:network)

    click_on "Compra feita"

    assert_error UNKNOWN_RESULT
    assert_no_button "Tentar de novo"
    assert_resynced
    assert_selector "##{dom_id(list_items(:milk))} .line-through", text: "Leite"
    click_on "Compra feita"
    assert_no_selector "#list_items", text: "Leite"
    assert_text "Compra guardada no histórico"

    make_next_request_fail(:network)
    click_button "Desfazer"

    assert_error UNKNOWN_RESULT
    assert_no_button "Tentar de novo"
    assert_resynced
    assert_no_selector "#list_items", text: "Leite"
    click_button "Desfazer"

    assert_selector "##{dom_id(list_items(:milk))}", text: "Leite"
    assert_selector "##{dom_id(list_items(:milk))} .line-through", text: "Leite"
  end

  private

  def row(name)
    "##{dom_id(list_items(name))}"
  end

  def assert_error(message)
    assert_selector "#mutation_status", text: message
  end

  def assert_no_error
    assert_no_selector "#mutation_status"
  end

  # The list was fetched again after the failure, so the action is free again.
  def assert_resynced
    assert_selector "body[data-resynced]"
  end

  # Every request fails until `window.__reachable` is true.
  def go_offline
    page.execute_script(<<~JS)
      const originalFetch = window.__alvaOriginalFetch ||= window.fetch.bind(window)
      window.__mutationAttempts = 0
      window.fetch = async (...args) => {
        const [resource, init = {}] = args
        if ((init.method || resource.method || "GET").toUpperCase() !== "GET") window.__mutationAttempts += 1
        if (!window.__reachable) throw new TypeError("Failed to fetch")
        return originalFetch(...args)
      }
    JS
  end

  # Injects browser transport outcomes around the real Rails request path.
  # `after_response` commits a real mutation and drops only the response.
  def make_next_request_fail(kind, request_delay: 0)
    page.execute_script(<<~JS, kind.to_s, request_delay)
      const kind = arguments[0]
      const requestDelay = arguments[1]
      delete document.body.dataset.resynced
      document.addEventListener("alva:mutation-resynced", (event) => {
        if (event.detail.success) document.body.dataset.resynced = "true"
      }, { once: true })
      const originalFetch = window.__alvaOriginalFetch ||= window.fetch.bind(window)
      window.__mutationAttempts = 0
      let failed = false
      window.fetch = async (...args) => {
        const [resource, init = {}] = args
        const method = (init.method || resource.method || "GET").toUpperCase()
        if (method !== "GET") window.__mutationAttempts += 1

        if (!failed) {
          failed = true
          if (requestDelay) await new Promise((resolve) => setTimeout(resolve, requestDelay))
          if (kind === "after_response") {
            await originalFetch(...args)
            throw new TypeError("Failed to fetch")
          }
          if (kind === "server") {
            const headers = new Headers(init.headers)
            headers.set("X-Alva-Test-Server-Error", "1")
            return originalFetch(resource, { ...init, headers })
          }
          throw new TypeError("Failed to fetch")
        }

        return originalFetch(...args)
      }
    JS
  end

  def make_mutation_and_resync_timeout
    page.execute_script(<<~JS)
      const originalFetch = window.__alvaOriginalFetch ||= window.fetch.bind(window)
      const originalSetTimeout = window.setTimeout.bind(window)
      window.setTimeout = (callback, delay, ...args) =>
        originalSetTimeout(callback, delay === 12000 ? 50 : delay, ...args)

      let mutationFailed = false
      let timeoutStarted = false
      window.fetch = async (...args) => {
        const [resource, init = {}] = args
        const url = new URL(resource.url || resource, window.location.href)
        const method = (init.method || resource.method || "GET").toUpperCase()
        if (!mutationFailed && method !== "GET") {
          mutationFailed = true
          throw new TypeError("Failed to fetch")
        }
        if (mutationFailed && !timeoutStarted && method === "GET" && url.pathname === "#{root_path}") {
          timeoutStarted = true
          return new Promise((_resolve, reject) => {
            init.signal.addEventListener("abort", () => reject(new DOMException("Timed out", "AbortError")), { once: true })
          })
        }
        return originalFetch(...args)
      }
    JS
  end
end
