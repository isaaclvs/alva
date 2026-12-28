# When a page changes while Capybara is looking at one of its elements, Chrome
# 158 can answer with an "unknown error" instead of "stale element". Capybara
# searches again on the second and fails the test on the first, so this one
# message gets its real meaning back. Every other unknown error still fails.
module ChromeStaleNode
  MESSAGE = "Node with given id does not belong to the document"

  private

  def execute(...)
    super
  rescue Selenium::WebDriver::Error::UnknownError => error
    raise unless error.message.include?(MESSAGE)

    raise Selenium::WebDriver::Error::StaleElementReferenceError, error.message
  end
end

Selenium::WebDriver::Remote::Bridge.prepend(ChromeStaleNode)
