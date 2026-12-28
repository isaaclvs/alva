require "test_helper"

class PasswordAttemptsIntegrationTest < ActionDispatch::IntegrationTest
  setup do
    @previous_digest = ENV["ALVA_PASSWORD_DIGEST"]
    ENV["ALVA_PASSWORD_DIGEST"] = BCrypt::Password.create("senha-de-teste", cost: 4).to_s
    clear_budgets
    https!
  end

  teardown do
    ENV["ALVA_PASSWORD_DIGEST"] = @previous_digest
    clear_budgets
  end

  test "changing the address inside one IPv6 network buys no extra attempts" do
    10.times { |n| log_in "errada", from: "2001:db8:1:2::#{n + 1}" }
    log_in "errada", from: "2001:db8:1:2::ffff"
    assert_response :too_many_requests

    log_in "errada", from: "2001:db8:1:3::1"
    assert_response :unprocessable_entity
  end

  test "login and pairing from many addresses share one ceiling, which ends with the window" do
    (PasswordAttempts::LIMIT - 1).times { |n| log_in "errada", from: "203.0.113.#{n + 1}" }
    pair "errada", from: "198.51.100.1"
    assert_response :unauthorized

    log_in "senha-de-teste", from: "198.51.100.2"
    assert_response :too_many_requests
    pair "senha-de-teste", from: "198.51.100.3"
    assert_response :too_many_requests

    travel PasswordAttempts::WINDOW + 1.second do
      log_in "senha-de-teste", from: "198.51.100.2"
      assert_redirected_to root_path
    end
  end

  test "one address alone does not lock the others out" do
    (PasswordAttempts::LIMIT * 2).times { log_in "errada", from: "203.0.113.1" }
    assert_response :too_many_requests

    log_in "senha-de-teste", from: "203.0.113.2"
    assert_redirected_to root_path
  end

  private

  def clear_budgets
    [ SessionsController::LOGIN_RATE_LIMIT_STORE, ApiPairing::RATE_LIMIT_STORE, PasswordAttempts::STORE ].each(&:clear)
  end

  def log_in(password, from:)
    post login_path, params: { password: password }, env: { "REMOTE_ADDR" => from }
  end

  def pair(password, from:)
    post "/api/v1/devices", params: { password: password }, env: { "REMOTE_ADDR" => from }
  end
end
