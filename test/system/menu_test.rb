require "application_system_test_case"

class MenuTest < ApplicationSystemTestCase
  test "Escape closes the menu and gives the focus back to its button" do
    visit root_path
    open_menu
    assert_selector "#add_screen details[open] a", text: "Compras"

    page.active_element.send_keys(:escape)

    assert_no_selector "#add_screen details.relative[open]"
    assert_selector "summary[aria-label='Mais opções']:focus"
  end

  test "a tap outside only closes the menu and never ticks the item behind it" do
    visit_list
    open_menu
    assert_selector "#list_screen details[open]"

    find("##{dom_id(list_items(:milk))} .shopping-check", visible: :all).click

    assert_no_selector "#list_screen details[open]"
    assert_selector "##{dom_id(list_items(:milk))} button[aria-pressed=false]"
    assert_predicate list_items(:milk).reload, :pending?

    click_button "Leite"
    assert_selector "##{dom_id(list_items(:milk))} .line-through"
  end

  test "tabbing past the menu closes it" do
    visit_list
    open_menu
    find("#list_screen details[open] a", text: "Compras").send_keys(:tab)

    assert_no_selector "#list_screen details.relative[open]"
  end

  test "a focus the app moves by itself leaves the menu open" do
    visit root_path
    open_menu
    assert_selector "#add_screen details[open]"

    page.execute_script("document.querySelector('#list_item_name').focus()")

    assert_selector "#list_item_name:focus"
    assert_selector "#add_screen details[open] a", text: "Compras"
  end

  test "the controls of the menu and of the correction form are 44px touch targets" do
    visit_list
    open_menu
    assert_touch_target "#list_screen summary[aria-label='Mais opções']", "#list_screen [data-controller=theme]",
      "#list_screen [data-color-picker-value-param=pink]", "#list_screen a[href='#{shopping_history_path}']"

    page.active_element.send_keys(:escape)
    click_on "Editar Leite"
    assert_field "Nome"
    assert_touch_target "#list_items input[type=submit]", "#list_items button[aria-label='Remover Leite']", "#list_items select"
  end
end
