require "test_helper"
require "support/chrome_session_reset"
require "support/chrome_stale_node"

class ApplicationSystemTestCase < ActionDispatch::SystemTestCase
  # Browser sessions are heavier than model tests. Keep the full suite stable
  # when its size crosses Rails' automatic parallelization threshold.
  parallelize(workers: 1)

  driven_by :selenium, using: :headless_chrome, screen_size: [ 390, 844 ] do |options|
    # Lets machines without a system Chrome point at another binary.
    options.binary = ENV["CHROME_BIN"] if ENV["CHROME_BIN"]
    # The motion layer is decoration and every rule of it has a
    # `prefers-reduced-motion` counterpart (MotionTokensTest keeps that true).
    # The browser is asked for it, the way CI emulators run Android with
    # ANIMATOR_DURATION_SCALE 0: a test reads a settled state instead of racing
    # a 120ms transition, so no assertion depends on animation timing.
    options.add_argument("--force-prefers-reduced-motion")
  end

  private

  # The app has two screens, switched by the bottom navigation: Adicionar
  # (where it opens) and Lista.
  def show_list
    find("#nav_list").click
    assert_selector "#list_screen:not([hidden])"
    assert_selector "#nav_list[aria-current=page]"
  end

  def show_add
    find("#nav_add").click
    assert_selector "#add_screen:not([hidden])"
    assert_selector "#nav_add[aria-current=page]"
  end

  def visit_list
    visit root_path
    show_list
  end

  # Connecting the cable makes the list fetch itself once more, and that
  # replaces every category. The status line stays up until the fetch is
  # rendered: wait for it before marking the page to see what is preserved.
  def wait_for_list_refresh
    connect_turbo_cable_stream_sources
    assert_no_selector "[data-list-refresh-target=status]"
  end

  def add_item(name)
    fill_in "Item", with: name
    click_button "Adicionar item"
  end

  # Theme, color, PDF and "Sair" live in the "⋯" menu of the visible screen.
  # With a block, the menu is closed again afterwards.
  def open_menu
    find("summary[aria-label='Mais opções']", match: :first).click
    return unless block_given?

    within("details[open]") { yield }
    find("details[open] > summary").click if page.has_css?("details[open]", wait: 0)
  end

  def toggle_theme(label)
    open_menu { click_button label }
  end

  # The search row is folded behind the list header's search button.
  def open_search
    find("button[aria-label='Buscar']").click
    assert_field "Buscar na lista"
  end

  # Removing is in the correction form (or a swipe on touch screens).
  def remove_item(name)
    click_link "Editar #{name}"
    click_button "Remover #{name}"
  end

  def focused_element_id
    page.evaluate_script("document.activeElement.id")
  end

  # The frequent touches of the Add screen stay at least 44 CSS px high (#145).
  def assert_touch_target(*selectors)
    heights = page.evaluate_script(<<~JS)
      #{selectors.to_json}.map((selector) => {
        const element = document.querySelector(selector)
        return element ? element.getBoundingClientRect().height : null
      })
    JS
    selectors.zip(heights).each do |selector, height|
      assert_not_nil height, "no element for #{selector}"
      assert_operator height, :>=, 44, "#{selector} is #{height}px high, under the 44px touch target"
    end
  end
end
