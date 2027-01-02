require "application_system_test_case"

class BuyAgainTest < ApplicationSystemTestCase
  test "no chips without purchase history" do
    visit root_path

    assert_selector "#buy_again", visible: :all
    assert_no_text "Comprar de novo"
  end

  test "an item bought on a finished trip shows up as a chip that adds it back" do
    visit_list
    click_button "Leite"
    assert_selector "##{dom_id(list_items(:milk))} .line-through"

    click_on "Compra feita"
    show_add

    within("#buy_again") do
      assert_text "Comprar de novo"
      assert_button "Leite"
      click_button "Leite"
    end

    within("#add_feedback") { assert_text "Leite adicionado em Laticínios" }
    assert_no_selector "#buy_again button", text: "Leite"
    assert_selector "#buy_again button", text: "Detergente"
    assert_equal "pending", ListItem.on_list.find_by!(name: "Leite").status

    show_list
    assert_selector "#list_items li", text: "Leite", count: 1
    assert_no_selector "#list_items li .line-through", text: "Leite"
  end

  test "only a few shortcuts are offered" do
    household = households(:home)
    trip = household.shopping_trips.create!(finished_at: 1.day.ago)
    8.times { |index| household.list_items.create!(name: "Antigo #{index}", status: :purchased, purchased_at: 1.day.ago, shopping_trip: trip) }

    visit root_path
    assert_selector "#buy_again button", count: BuyAgainSuggestions::LIMIT
  end

  test "each chip is at least 44px tall" do
    visit_list
    click_button "Leite"
    click_on "Compra feita"

    show_add
    assert_selector "#buy_again button"
    assert_touch_target "#buy_again button"
  end

  # --- cadence (issue #163) ---

  test "a name the house buys on a rhythm is labelled once the rhythm passes, and the due ones come first" do
    household = households(:home)
    trip = household.shopping_trips.create!(finished_at: 1.day.ago)
    household.list_items.create!(name: "Detergente", status: :purchased, purchased_at: 1.day.ago, shopping_trip: trip)

    travel_to Time.zone.local(2026, 11, 18, 9) do
      [ Date.new(2026, 10, 5), Date.new(2026, 10, 15), Date.new(2026, 10, 29) ].each do |date|
        rhythm = household.shopping_trips.create!(finished_at: Time.zone.local(date.year, date.month, date.day, 10))
        household.list_items.create!(name: "Arroz", status: :purchased, purchased_at: rhythm.finished_at, shopping_trip: rhythm)
      end

      visit root_path
      show_add

      within("#buy_again") do
        assert_text "costuma acabar a cada ~12 dias"
        assert_selector "button[data-buy-again-dismiss=Arroz]", text: "Agora não"
      end
      # The due one is first, even though it was bought fewer times than the rest.
      within("#buy_again") { assert_selector "[data-buy-again-suggestion='Arroz']", match: :first }
      assert_touch_target "#buy_again button"
    end
  end

  test "a due suggestion takes one line on a phone, and a long name keeps its two notes together" do
    household = households(:home)
    travel_to Time.zone.local(2026, 11, 18, 9) do
      [ Date.new(2026, 10, 5), Date.new(2026, 10, 15), Date.new(2026, 10, 29) ].each do |date|
        rhythm = household.shopping_trips.create!(finished_at: Time.zone.local(date.year, date.month, date.day, 10))
        [ "Arroz", "Papel higiênico folha dupla" ].each do |name|
          household.list_items.create!(name: name, status: :purchased, purchased_at: rhythm.finished_at, shopping_trip: rhythm)
        end
      end

      visit root_path
      show_add
      page.current_window.resize_to(360, 800)
      assert_selector "[data-buy-again-dismiss]", count: 2

      box = ->(selector) { page.evaluate_script("document.querySelector(#{selector.to_json}).getBoundingClientRect().toJSON()") }
      assert_operator box.("[data-buy-again-suggestion=Arroz]")["height"], :<, 60
      long = "[data-buy-again-suggestion^=Papel]"
      assert_operator box.(long)["height"], :<, 110
      assert_in_delta box.("#{long} span.flex-1")["y"] + box.("#{long} span.flex-1")["height"] / 2,
        box.("#{long} [data-buy-again-dismiss]")["y"] + box.("#{long} [data-buy-again-dismiss]")["height"] / 2, 2
      assert_operator page.evaluate_script("document.documentElement.scrollWidth - document.documentElement.clientWidth"), :<=, 0
    end
  ensure
    page.current_window.resize_to(390, 844)
  end

  test "Agora não hides the due label on this device for a few days" do
    household = households(:home)
    travel_to Time.zone.local(2026, 11, 18, 9) do
      [ Date.new(2026, 10, 5), Date.new(2026, 10, 15), Date.new(2026, 10, 29) ].each do |date|
        rhythm = household.shopping_trips.create!(finished_at: Time.zone.local(date.year, date.month, date.day, 10))
        household.list_items.create!(name: "Arroz", status: :purchased, purchased_at: rhythm.finished_at, shopping_trip: rhythm)
      end

      visit root_path
      show_add
      within("#buy_again") { click_button "Agora não" }

      assert_no_text "costuma acabar"
      assert_no_selector "#buy_again button[data-buy-again-dismiss]"
      assert_selector "#buy_again [data-buy-again-suggestion][hidden]", visible: :all
      assert_selector "#buy_again button", text: "Arroz", visible: :all

      # The device remembers it across a reload (localStorage, never the server).
      visit root_path
      show_add
      assert_no_text "costuma acabar"

      # The other phone never heard of it.
      using_session(:other) do
        visit root_path
        show_add
        assert_text "costuma acabar a cada ~12 dias"
      end
    end
  end

  test "chips update live on another open session" do
    using_session(:other) do
      visit root_path
      connect_turbo_cable_stream_sources
      assert_no_text "Comprar de novo"
    end

    visit_list
    click_on "Compra feita"
    show_add
    within("#buy_again") { assert_button "Detergente" }

    using_session(:other) do
      within("#buy_again") { assert_button "Detergente" }
    end

    click_button "Detergente"
    assert_text "Detergente adicionado"

    using_session(:other) do
      assert_no_text "Comprar de novo"
      show_list
      assert_selector "#list_items li", text: "Detergente"
    end
  end
end
