require "test_helper"

class Api::V1::WebSessionsControllerTest < ActionDispatch::IntegrationTest
  # What Hotwire Native sends: its own prefix before the system WebView's agent.
  WEB_VIEW = "Hotwire Native Android; Turbo Native Android; bridge-components: []; " \
    "Mozilla/5.0 (Linux; Android 16; Pixel 8 Build/BP2A; wv) AppleWebKit/537.36 (KHTML, like Gecko) " \
    "Version/4.0 Chrome/%d.0.0.0 Mobile Safari/537.36"

  setup do
    @previous_digest = ENV["ALVA_PASSWORD_DIGEST"]
    ENV["ALVA_PASSWORD_DIGEST"] = BCrypt::Password.create("senha-da-casa", cost: 4).to_s
    @home = households(:home)
    @device, @token = AndroidDevice.issue(household: @home, name: "Sync", scope: AndroidDevice::SYNC)
    https!
  end

  teardown { ENV["ALVA_PASSWORD_DIGEST"] = @previous_digest }

  test "a sync credential opens the web pages without the password" do
    get root_path
    assert_redirected_to login_path

    open_session_with(@token)

    assert_response :no_content
    assert_empty response.body
    assert_equal "no-store", response.headers["Cache-Control"]
    get root_path
    assert_response :success
  end

  test "the cookie has the protections and the lifetime of the login one" do
    freeze_time do
      open_session_with(@token)
      from_credential = access_cookie_attributes
      post login_path, params: { password: "senha-da-casa" }

      assert_equal access_cookie_attributes, from_credential
    end
    assert_includes access_cookie_attributes, "httponly"
    assert_includes access_cookie_attributes, "secure"
    assert_includes access_cookie_attributes, "samesite=lax"
  end

  test "neither the credential nor the password digest is readable in the answer" do
    open_session_with(@token)

    assert_not_includes response.headers.to_h.to_s, @token
    assert_not_includes response.headers.to_h.to_s, HouseholdAccess.token
  end

  test "rotating the password ends the session and the credential that opened it" do
    open_session_with(@token)
    ENV["ALVA_PASSWORD_DIGEST"] = BCrypt::Password.create("outra-senha", cost: 4).to_s

    get root_path
    assert_redirected_to login_path
    open_session_with(@token)
    assert_response :unauthorized
  end

  test "missing, unknown and revoked credentials open nothing" do
    post "/api/v1/web_session"
    assert_refused :unauthorized, "unauthorized"

    open_session_with("nao-existe")
    assert_refused :unauthorized, "unauthorized"

    @device.revoke!
    open_session_with(@token)
    assert_refused :unauthorized, "unauthorized"
  end

  test "the widget's add_only credential is forbidden" do
    _, add_only = AndroidDevice.issue(household: @home, name: "Widget")

    open_session_with(add_only)

    assert_refused :forbidden, "forbidden_scope"
  end

  test "it cannot be opened by a link" do
    get "/api/v1/web_session", headers: bearer(@token)

    assert_response :not_found
    assert_nil response.headers["Set-Cookie"]
  end

  # ApplicationController refuses old browsers; the app's web view must not be
  # mistaken for one.
  test "the pages open in the app's web view" do
    open_session_with(@token)

    get root_path, headers: { "User-Agent" => format(WEB_VIEW, 143) }
    assert_response :success
    get root_path, headers: { "User-Agent" => format(WEB_VIEW, 100) }
    assert_response :not_acceptable
  end

  private

  def open_session_with(token) = post("/api/v1/web_session", headers: bearer(token))

  def bearer(token) = { "Authorization" => "Bearer #{token}" }

  def assert_refused(status, error)
    assert_response status
    assert_equal({ "error" => error }, response.parsed_body)
    assert_nil response.headers["Set-Cookie"]
    get root_path
    assert_redirected_to login_path
  end

  def access_cookie_attributes
    line = Array(response.headers["Set-Cookie"]).flat_map(&:lines).find { |value| value.start_with?("#{HouseholdAccess::COOKIE}=") }
    line.strip.downcase.split("; ").drop(1).sort
  end
end
