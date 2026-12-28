require "test_helper"

class PasswordAttemptsTest < ActiveSupport::TestCase
  test "IPv6 counts by /64 and IPv4 by address" do
    assert_equal PasswordAttempts.network("2001:db8:1:2::1"), PasswordAttempts.network("2001:db8:1:2:ffff::9")
    assert_not_equal PasswordAttempts.network("2001:db8:1:2::1"), PasswordAttempts.network("2001:db8:1:3::1")
    assert_not_equal PasswordAttempts.network("203.0.113.1"), PasswordAttempts.network("203.0.113.2")
    assert_equal "203.0.113.1", PasswordAttempts.network("::ffff:203.0.113.1")
  end

  test "an address that cannot be read still has a budget" do
    assert_equal "unknown", PasswordAttempts.network("unknown")
    assert_equal "", PasswordAttempts.network(nil)
  end
end
