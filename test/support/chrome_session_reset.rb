# Capybara 3.40 ends every session by clearing the storage of origin "*". Chrome
# 158 refuses that ("* is not a valid URL"), which failed every system test in
# its teardown. This clears the same data with calls Chrome accepts: all the
# browser's cookies, then the rest for the origin the app was served from.
#
# Drop it when Capybara stops sending "*".
module ChromeSessionReset
  private

  def execute_cdp(command, params = {})
    return super unless command == "Storage.clearDataForOrigin" && params[:origin] == "*"

    super("Network.clearBrowserCookies")
    server = Capybara.current_session.server
    super(command, params.merge(origin: "http://#{server.host}:#{server.port}")) if server
  end
end

Capybara::Selenium::Driver::ChromeDriver.prepend(ChromeSessionReset)
