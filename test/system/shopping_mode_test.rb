require "application_system_test_case"

class ShoppingModeSystemTest < ApplicationSystemTestCase
  teardown do
    page.current_window.resize_to(390, 844)
  end

  test "starting and leaving shopping changes no data and shows the checklist only" do
    before = ListItem.order(:id).pluck(:id, :name, :status, :lock_version, :shopping_trip_id)
    visit_list
    assert_link "Editar Leite"
    open_menu { assert_link "Baixar PDF" }

    click_button "Iniciar compras"

    assert_selector "html[data-shopping-mode=on]"
    assert_selector "h1", text: "Em compras"
    assert_selector "#list_summary", text: "1 pendente · 1 comprado"
    assert_equal "shopping_title", focused_element_id
    assert_no_button "Iniciar compras"
    assert_no_link "Editar Leite"
    assert_no_button "Remover Leite"
    assert_no_link "Baixar PDF"
    assert_no_selector "summary[aria-label='Mais opções']"
    assert_no_button "Tema claro"
    assert_no_selector "nav[aria-label=Telas]"
    assert_no_button "Adicionar"
    assert_selector "#category_#{categories(:dairy).id}", text: "Laticínios"
    assert_no_button "Detergente"
    assert_button "Mostrar comprados (1)"
    assert_button "Compra feita"
    assert_button "Sair das compras"

    click_button "Sair das compras"

    assert_no_selector "html[data-shopping-mode]"
    assert_selector "h1", text: "Lista de compras"
    assert_link "Editar Leite"
    assert_selector "#list_screen summary[aria-label='Mais opções']"
    assert_selector "nav[aria-label=Telas]"
    assert_equal "Iniciar compras", page.evaluate_script("document.activeElement.textContent.trim()")
    assert_selector "#list_screen:not([hidden])"
    assert_equal before, ListItem.order(:id).pluck(:id, :name, :status, :lock_version, :shopping_trip_id)
    assert_equal 0, ShoppingTrip.count
  end

  test "a ticked row leaves the checklist and the focus goes on to the next one" do
    households(:home).add_item("Banana")
    households(:home).add_item("Tahine")
    visit_list
    click_button "Iniciar compras"
    assert_button "Mostrar comprados (1)"

    click_button "Leite"
    assert_no_button "Leite"
    assert_button "Mostrar comprados (2)"
    within("#category_#{categories(:dairy).id} h2") { assert_text "tudo pego" }
    assert_equal dom_id(ListItem.find_by!(name: "Tahine")), page.evaluate_script("document.activeElement.closest('li').id")
  end

  test "Mostrar comprados survives broadcasts, and leaving and coming back starts clean" do
    visit_list
    connect_turbo_cable_stream_sources
    click_button "Iniciar compras"
    click_button "Mostrar comprados (1)"
    assert_button "Detergente"
    assert_button "Ocultar comprados"

    households(:home).add_item("Banana")
    assert_button "Banana"
    assert_button "Ocultar comprados"
    assert_button "Detergente"

    click_button "Ocultar comprados"
    assert_no_button "Detergente"
    households(:home).add_item("Tahine")
    assert_button "Tahine"
    assert_no_button "Detergente"
    assert_button "Mostrar comprados (1)"

    click_button "Mostrar comprados (1)"
    leave_shopping
    assert_button "Detergente"
    assert_no_button "Ocultar comprados"
    click_button "Iniciar compras"
    assert_no_button "Detergente"
  end

  test "the end of the purchase shows one message at a time" do
    visit_list
    connect_turbo_cable_stream_sources
    click_button "Iniciar compras"
    click_button "Leite"

    assert_text "Tudo pego. Toque em Compra feita para fechar."
    assert_no_text "Nenhum item encontrado."
    assert_no_text "tudo pego", exact: true

    open_search
    fill_in "Buscar na lista", with: "xyz"
    assert_text "Nenhum item encontrado."
    assert_no_text "Tudo pego."
    click_button "Buscar"
    assert_text "Tudo pego."

    click_button "Compra feita"
    assert_text "Tudo comprado. A lista está limpa."
    assert_no_text "Tudo pego."
    assert_no_text "Nada na lista por enquanto."
    assert_no_text "Nenhum item encontrado."
    assert_selector "html[data-shopping-mode=on]"

    click_button "Desfazer"
    assert_text "Tudo pego. Toque em Compra feita para fechar."
    assert_no_text "Tudo comprado."
    click_button "Compra feita"
    assert_text "Tudo comprado."

    visit root_path
    assert_text "Tudo comprado. A lista está limpa."
    connect_turbo_cable_stream_sources
    households(:home).add_item("Banana")
    assert_button "Banana"
    assert_no_text "Tudo comprado."

    households(:home).remove_item(ListItem.find_by!(name: "Banana"))
    within("#list_items") { click_button "Sair das compras" }
    assert_no_selector "html[data-shopping-mode]"
    assert_text "Nada na lista por enquanto."
    assert_button "Adicionar itens"
  end

  test "the checklist toggles items and keeps keyboard focus on the row" do
    visit_list
    click_button "Iniciar compras"
    click_button "Mostrar comprados (1)"

    click_button "Leite"
    assert_selector "##{dom_id(list_items(:milk))} .line-through", text: "Leite"
    assert_selector "#list_summary", text: "0 pendentes · 2 comprados"
    assert list_items(:milk).reload.purchased?
    assert_equal dom_id(list_items(:milk)), page.evaluate_script("document.activeElement.closest('li').id")

    click_button "Detergente"
    assert_selector "##{dom_id(list_items(:detergent))} button[aria-pressed=false]"
    assert_selector "html[data-shopping-mode=on]"
  end

  test "marking an item buzzes only while shopping" do
    visit_list
    page.execute_script("window.buzzes = []; navigator.vibrate = (ms) => window.buzzes.push(ms)")
    click_button "Leite"
    assert_selector ".shopping-toggle[aria-pressed=true]", text: "Leite"
    assert_empty page.evaluate_script("window.buzzes")

    click_button "Leite"
    assert_selector ".shopping-toggle[aria-pressed=false]", text: "Leite"
    click_button "Iniciar compras"
    click_button "Leite"
    assert_no_button "Leite"
    assert_equal [ 40 ], page.evaluate_script("window.buzzes")
  end

  test "the mode and the list screen survive a reload, even if Adicionar was saved" do
    visit root_path
    assert_selector "#add_screen:not([hidden])"
    show_list
    click_button "Iniciar compras"

    visit root_path
    assert_selector "html[data-shopping-mode=on]"
    assert_selector "#list_screen:not([hidden])"
    assert_selector "h1", text: "Em compras"
    assert_no_link "Editar Leite"
    assert_not_equal "list_item_name", focused_element_id
    assert_no_selector "#nav_add"

    page.driver.browser.manage.add_cookie(name: "screen", value: "add", path: "/")
    visit root_path
    assert_selector "#list_screen:not([hidden])"
    assert_selector "#add_screen[hidden]", visible: :all

    click_button "Sair das compras"
    visit root_path
    assert_no_selector "html[data-shopping-mode]"
  end

  test "rows that arrive by broadcast or refresh keep their controls hidden" do
    visit_list
    connect_turbo_cable_stream_sources
    click_button "Iniciar compras"

    households(:home).add_item("Banana")
    within("#category_#{categories(:produce).id}") { assert_button "Banana" }
    assert_no_link "Editar Banana"
    assert_no_button "Remover Banana"
    assert_no_selector "nav[aria-label=Telas]"

    ListItem.insert!({ name: "Cebola", normalized_name: "cebola", household_id: households(:home).id,
      category_id: categories(:produce).id, public_id: SecureRandom.uuid })
    page.execute_script(<<~JS)
      document.dispatchEvent(new CustomEvent("list-refresh:request", { detail: { reason: "shopping-test", force: true } }))
    JS
    within("#category_#{categories(:produce).id}") { assert_button "Cebola" }
    assert_no_link "Editar Cebola"
    assert_no_button "Remover Cebola"
    assert_no_link "Baixar PDF"
    assert_selector "html[data-shopping-mode=on]"
  end

  test "another device is independent and keeps its normal list" do
    using_session(:shopping) do
      visit_list
      connect_turbo_cable_stream_sources
    end

    visit_list
    click_button "Iniciar compras"
    click_button "Leite"
    assert_no_button "Leite"

    using_session(:shopping) do
      assert_selector "##{dom_id(list_items(:milk))} .line-through"
      assert_no_selector "html[data-shopping-mode]"
      assert_link "Editar Leite"
      assert_selector "nav[aria-label=Telas]"
      assert_selector "h1", text: "Lista de compras"
    end
  end

  test "the toast never covers the footer of the checklist" do
    visit_list
    click_button "Iniciar compras"

    click_button "Leite"
    assert_selector "#toast", text: "Leite marcado"
    # One row or none left: the footer is at the bottom of a short list too.
    boxes = page.evaluate_script(<<~JS)
      (() => {
        const rect = (selector) => document.querySelector(selector).getBoundingClientRect()
        return { toast: rect("#toast > [role=status]").bottom, finish: rect("#list_finish button:last-child").top,
                 footer: rect("#list_finish").bottom, viewport: window.innerHeight }
      })()
    JS
    assert_operator boxes["toast"], :<=, boxes["finish"]
    assert_in_delta boxes["viewport"], boxes["footer"], 1
  end

  test "Compra feita stays in view without scrolling a long list" do
    12.times { |n| households(:home).list_items.create!(name: "Item longo #{n}", category: categories(:produce)) }
    visit_list
    click_button "Iniciar compras"
    assert_selector "h1", text: "Em compras"

    layout = page.evaluate_script(<<~JS)
      (() => {
        const list = document.querySelector("#list_items")
        const button = document.querySelector("#list_finish form button")
        const box = button.getBoundingClientRect()
        const atCenter = document.elementFromPoint(box.left + box.width / 2, box.top + box.height / 2)
        return { scrolls: list.scrollHeight > list.clientHeight, onTop: button.contains(atCenter),
                 listBottom: list.getBoundingClientRect().bottom, top: box.top }
      })()
    JS

    assert layout["scrolls"], "the list must be longer than the screen for this test"
    assert layout["onTop"], "Compra feita is out of view or covered"
    assert_operator layout["listBottom"], :<=, layout["top"]
  end

  test "Compra feita keeps shopping, offers undo here only, and carries pending items" do
    households(:home).add_item("Banana")
    visit_list
    connect_turbo_cable_stream_sources
    using_session(:shopping) do
      visit_list
      connect_turbo_cable_stream_sources
    end
    click_button "Iniciar compras"

    click_button "Compra feita"

    assert_selector "#toast", text: "Compra guardada no histórico"
    assert_selector "html[data-shopping-mode=on]"
    assert_no_selector "##{dom_id(list_items(:detergent))}"
    assert_button "Banana"
    assert_equal [ "Detergente" ], ShoppingTrip.last.list_items.pluck(:name)
    using_session(:shopping) do
      assert_no_selector "##{dom_id(list_items(:detergent))}"
      assert_no_selector "#toast", text: "Compra guardada no histórico"
    end

    click_button "Desfazer"
    click_button "Mostrar comprados (1)"
    assert_selector "##{dom_id(list_items(:detergent))} .line-through"
    assert_equal 0, ShoppingTrip.count
    assert_selector "html[data-shopping-mode=on]"
    assert_no_link "Editar Leite"
  end

  test "an empty list in shopping mode shows a message and still lets you leave" do
    ListItem.delete_all
    visit_list
    assert_no_button "Iniciar compras"
    page.driver.browser.manage.add_cookie(name: "shopping_mode", value: "on", path: "/")
    visit root_path

    assert_selector "h1", text: "Em compras"
    assert_text "Nada na lista por enquanto."
    assert_no_button "Adicionar itens"
    assert_no_selector "nav[aria-label=Telas]"
    click_button "Sair das compras"
    assert_selector "h1", text: "Lista de compras"
    assert_button "Adicionar itens"
  end

  test "an open correction blocks starting and keeps the draft" do
    visit_list
    click_on "Editar Leite"
    fill_in "Nome", with: "Leite integral"

    assert_selector "#shopping_editing_hint", text: "Salve ou cancele a edição"
    # The hint takes the button's place on screen; its name stays for screen readers.
    assert_selector "button[aria-disabled=true][aria-describedby=shopping_editing_hint]", text: "Iniciar compras", visible: :all
    find("button[aria-disabled=true]", text: "Iniciar compras", visible: :all).click

    assert_no_selector "html[data-shopping-mode]"
    assert_field "Nome", with: "Leite integral"
    assert_equal "list_item[name]", page.evaluate_script("document.activeElement.name")

    click_on "Cancelar"
    assert_no_selector "#shopping_editing_hint", visible: :visible
    assert_selector "button[aria-disabled=false]", text: "Iniciar compras"
    click_button "Iniciar compras"
    assert_selector "html[data-shopping-mode=on]"
  end

  test "opening a correction does not move the list down for the hint" do
    visit_list
    page.current_window.resize_to(390, 844)
    header = "document.querySelector('.list-screen-header').getBoundingClientRect().height"
    before = page.evaluate_script(header)

    click_on "Editar Leite"
    assert_selector "#shopping_editing_hint", text: "Salve ou cancele a edição"

    assert_in_delta before, page.evaluate_script(header), 1
  end

  test "mobile and desktop have no horizontal overflow in both themes while shopping" do
    visit_list
    click_button "Iniciar compras"

    [ [ 390, 844 ], [ 820, 1000 ], [ 1440, 1000 ] ].each do |width, height|
      page.current_window.resize_to(width, height)
      assert_selector "html[data-shopping-mode=on]"
      assert_no_selector "nav[aria-label=Telas]"
      assert page.evaluate_script("document.documentElement.scrollWidth <= window.innerWidth"), "overflow at #{width}"
      assert_operator row_height("Leite"), :>=, 48
    end

    page.current_window.resize_to(1440, 1000)
    assert_operator page.evaluate_script("document.querySelector('.app-shell').getBoundingClientRect().left"), :>, 100
    assert_equal 2, page.evaluate_script("getComputedStyle(document.querySelector('.shopping-categories')).gridTemplateColumns.split(' ').length")

    click_button "Sair das compras"
    toggle_theme "Tema claro"
    click_button "Iniciar compras"
    assert_selector "html[data-theme=light][data-shopping-mode=on]"
    assert page.evaluate_script("document.documentElement.scrollWidth <= window.innerWidth")
    assert_no_selector "nav[aria-label=Telas]"
  end

  private

  # The finished checklist offers the way out in its message too.
  def leave_shopping
    click_button "Sair das compras", match: :first
  end

  def row_height(name)
    page.evaluate_script("Array.from(document.querySelectorAll('#list_items button')).find((b) => b.textContent.includes(#{name.to_json})).getBoundingClientRect().height")
  end

  test "each aisle says what is left while shopping, and the list only counts once something is bought" do
    households(:home).list_items.create!(name: "Iogurte", category: categories(:dairy))
    households(:home).add_item("Banana")
    visit_list
    within("#category_#{categories(:dairy).id} h2") { assert_no_text "/" }

    click_button "Iniciar compras"
    within("#category_#{categories(:dairy).id} h2") { assert_text "2 restantes" }

    click_button "Leite"
    within("#category_#{categories(:dairy).id} h2") { assert_text "1 restante" }
    click_button "Iogurte"
    within("#category_#{categories(:dairy).id} h2") { assert_text "tudo pego" }

    click_button "Sair das compras"
    within("#category_#{categories(:dairy).id} h2") { assert_text "2/2" }
  end
end
