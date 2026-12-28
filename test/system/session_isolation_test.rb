require "application_system_test_case"

# ChromeSessionReset replaces how Capybara clears the browser between tests, so
# what one test leaves in the browser must still never reach the next.
class SessionIsolationTest < ApplicationSystemTestCase
  test "resetting the session clears cookies and local storage" do
    visit root_path
    page.execute_script(<<~JS)
      document.cookie = "leaked=yes; path=/"
      localStorage.setItem("leaked", "yes")
    JS
    assert_includes page.evaluate_script("document.cookie"), "leaked=yes"

    Capybara.reset_sessions!
    visit root_path

    assert_not_includes page.evaluate_script("document.cookie"), "leaked"
    assert_nil page.evaluate_script("localStorage.getItem('leaked')")
  end
end
