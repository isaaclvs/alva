require "application_system_test_case"

# What is on screen has to survive the list being replaced: the other phone adds
# something, the app comes back to the foreground, a correction closes.
class ListPlaceTest < ApplicationSystemTestCase
  teardown do
    page.current_window.resize_to(390, 844)
  end

  test "a refreshed list stays at the row being read, also when rows arrive above it" do
    fill_list
    visit_list
    wait_for_list_refresh
    row = "##{dom_id(ListItem.find_by!(name: "Item 20"))}"
    scroll_to_row row
    before = top_of(row)

    households(:home).add_item("Abacate")

    assert_selector "#list_items li", text: "Abacate", visible: :all
    assert_in_delta before, top_of(row), 2
  end

  test "the checklist keeps its place when the app comes back to the foreground" do
    fill_list
    visit_list
    wait_for_list_refresh
    click_button "Iniciar compras"
    row = "##{dom_id(ListItem.find_by!(name: "Item 20"))}"
    scroll_to_row row
    before = top_of(row)

    page.execute_script(<<~JS)
      document.querySelector("#list_items").dataset.old = "true"
      document.dispatchEvent(new CustomEvent("list-refresh:request", { detail: { reason: "test", force: true } }))
    JS

    assert_no_selector "#list_items[data-old]"
    assert_in_delta before, top_of(row), 2
  end

  test "a refreshed list keeps its place when the row at its edge is the one that left" do
    fill_list
    visit_list
    wait_for_list_refresh
    leaving = ListItem.find_by!(name: "Item 10")
    reading = "##{dom_id(ListItem.find_by!(name: "Item 15"))}"
    page.execute_script("document.querySelector('##{dom_id(leaving)}').scrollIntoView({ block: 'start' })")
    before = top_of(reading)

    households(:home).remove_item(leaving)

    assert_no_selector "#list_items li", text: "Item 10", visible: :all
    assert_in_delta before, top_of(reading), 2
  end

  test "the row being read stays on screen when the keyboard makes the window short and tall again" do
    fill_list
    visit_list
    wait_for_list_refresh
    row = "##{dom_id(ListItem.find_by!(name: "Item 20"))}"
    scroll_to_row row
    before = top_of(row)

    page.current_window.resize_to(390, 540)
    wait_until { page.evaluate_script("document.querySelector('#list_screen').scrollTop") > 0 }
    assert_operator top_of(row), :>=, 0
    assert_operator bottom_of(row), :<=, page.evaluate_script("innerHeight")

    page.current_window.resize_to(390, 844)
    wait_until { page.evaluate_script("document.querySelector('#list_items').scrollTop") > 0 }
    assert_in_delta before, top_of(row), 2
  end

  test "a row that Tab reveals stops above the toast" do
    fill_list
    visit_list
    remove_item "Item 1"
    assert_selector "#toast", text: "Item 1 removido"

    row = "##{dom_id(ListItem.find_by!(name: "Item 14"))}"
    assert_operator top_of(row), :>, top_of("#toast [role=status]")
    reveal row

    assert_operator bottom_of(row), :<=, top_of("#toast [role=status]")
  end

  test "a row that Tab reveals in the checklist stops above the footer" do
    fill_list
    visit_list
    click_button "Iniciar compras"
    click_button "Item 1", exact: true
    assert_selector "#list_finish:not([hidden])"

    row = "##{dom_id(ListItem.find_by!(name: "Item 14"))}"
    reveal row

    assert_operator bottom_of(row), :<=, top_of("#list_finish")
  end

  test "in a short window the rows are reachable and the search goes to the top" do
    fill_list
    visit_list
    page.current_window.resize_to(500, 560)

    page.execute_script("document.querySelector('#list_screen').scrollTop = 1e6")
    assert_operator lowest_bottom("#list_items li"), :<=, page.evaluate_script("document.querySelector('.app-navigation').getBoundingClientRect().top")
    assert_operator lowest_bottom("#list_items li"), :>, 0

    page.execute_script("document.querySelector('#list_screen').scrollTop = 0")
    fill_in "Buscar na lista", with: "Item 2"
    page.current_window.resize_to(500, 520)
    assert_selector "#list_items li", text: "Item 20"
    assert_operator top_of("#list_search"), :<, 20

    page.execute_script("document.querySelector('#list_search').blur()")
    click_button "Iniciar compras"
    click_button "Item 1", exact: true
    footer = page.evaluate_script("document.querySelector('#list_finish').getBoundingClientRect().bottom - innerHeight")
    assert_in_delta 0, footer, 1
  end

  test "cancelling, saving and removing from the keyboard keep the focus on a row" do
    households(:home).list_items.create!(name: "Iogurte", category: categories(:dairy))
    visit_list
    wait_for_list_refresh

    open_correction "Leite"
    find_link("Cancelar").send_keys(:enter)
    assert_focused_link "Editar Leite"

    open_correction "Leite"
    find_field("Nome").send_keys(:enter)
    assert_no_field "Nome"
    assert_focused_link "Editar Leite"

    open_correction "Iogurte"
    find_button("Remover Iogurte").send_keys(:enter)
    assert_selector "#toast", text: "Iogurte removido"
    assert_focused_link "Editar Leite"
  end

  private

  def fill_list
    24.times { |n| households(:home).list_items.create!(name: format("Item %d", n + 1), category: categories(:produce)) }
  end

  def scroll_to_row(row)
    page.execute_script("document.querySelector(#{row.to_json}).scrollIntoView({ block: 'center' })")
    assert_operator page.evaluate_script("document.querySelector('#list_items').scrollTop"), :>, 0
    # The page hears about a scroll one frame later; nobody scrolls and opens the
    # keyboard within the same frame, but the test would.
    page.evaluate_async_script("requestAnimationFrame(() => requestAnimationFrame(arguments[0]))")
  end

  def top_of(selector)
    page.evaluate_script("document.querySelector(#{selector.to_json}).getBoundingClientRect().top")
  end

  # The bottom edge of the lowest visible element that matches: what the end of
  # the list has to leave clear.
  def lowest_bottom(selector)
    page.evaluate_script(<<~JS)
      Math.max(...Array.from(document.querySelectorAll(#{selector.to_json})).filter((element) => element.checkVisibility())
        .map((element) => element.getBoundingClientRect().bottom))
    JS
  end

  # What the keyboard does to a control below the fold: the least scrolling that
  # brings it in, stopping at the scroll padding.
  def reveal(selector)
    page.execute_script("document.querySelector(#{selector.to_json}).scrollIntoView({ block: 'nearest' })")
  end

  def bottom_of(selector)
    page.evaluate_script("document.querySelector(#{selector.to_json}).getBoundingClientRect().bottom")
  end

  def wait_until
    page.document.synchronize { raise Capybara::ExpectationNotMet, "condition not met" unless yield }
  end

  def open_correction(name)
    find_link("Editar #{name}").send_keys(:enter)
    assert_field "Nome", with: name
  end

  def assert_focused_link(label)
    assert_selector "a[aria-label='#{label}']:focus"
  end
end
