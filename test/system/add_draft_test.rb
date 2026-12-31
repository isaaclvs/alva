require "application_system_test_case"

# On a slow network the next name is typed before the last add is answered. The
# answer brings an empty form and must not take that text away.
class AddDraftTest < ApplicationSystemTestCase
  setup { visit root_path }

  test "a name typed while the last one is being sent survives the answer" do
    hold_mutations
    add_item "Banana"
    fill_in "Item", with: "pão, café"
    release_mutations

    assert_selector "#recent_adds_list", text: "Banana"
    assert_field "Item", with: "pão, café"
    assert_equal "list_item_name", focused_element_id

    click_button "Adicionar item"
    assert_selector "#recent_adds_list", text: "café"
    assert_field "Item", with: ""
  end

  test "the field is emptied when nothing else was typed" do
    add_item "Banana"

    assert_selector "#recent_adds_list", text: "Banana"
    assert_field "Item", with: ""
  end

  test "a duplicate answer keeps the draft too" do
    hold_mutations
    add_item "Leite"
    fill_in "Item", with: "pão"
    release_mutations

    assert_selector "#add_feedback", text: "já está na lista"
    assert_field "Item", with: "pão"
  end

  test "a Comprar de novo shortcut leaves the draft alone" do
    household = households(:home)
    trip = household.shopping_trips.create!(finished_at: 2.days.ago)
    household.list_items.create!(name: "Granola", status: :purchased, purchased_at: trip.finished_at, shopping_trip: trip)
    visit root_path
    fill_in "Item", with: "pão"

    within("#buy_again") { click_button "Granola" }

    assert_selector "#recent_adds_list", text: "Granola"
    assert_field "Item", with: "pão"
  end

  test "names past the 30th stay in the field and go with the next add" do
    add_item (1..32).map { |n| "item #{n}" }.join(", ")

    assert_selector "#add_feedback", text: "30 itens adicionados · 30 ficaram em Outros · 2 ficaram no campo para adicionar em seguida"
    assert_field "Item", with: "item 31, item 32"

    click_button "Adicionar item"
    assert_selector "#add_feedback", text: "2 itens adicionados"
    assert_field "Item", with: ""
  end

  test "names past the 30th join what was typed meanwhile" do
    hold_mutations
    add_item (1..31).map { |n| "item #{n}" }.join(", ")
    fill_in "Item", with: "pão"
    release_mutations

    assert_selector "#add_feedback", text: "1 ficou no campo"
    assert_field "Item", with: "item 31, pão"
  end

  private

  # Mutations wait in the browser until release_mutations, so the order of the
  # typing and the answer does not depend on timing.
  def hold_mutations
    page.execute_script(<<~JS)
      const originalFetch = window.fetch.bind(window)
      const released = new Promise((resolve) => { window.__releaseMutations = resolve })
      window.fetch = async (resource, init = {}) => {
        const method = (init.method || resource.method || "GET").toUpperCase()
        if (method !== "GET") await released
        return originalFetch(resource, init)
      }
    JS
  end

  def release_mutations
    page.execute_script("window.__releaseMutations()")
  end
end
