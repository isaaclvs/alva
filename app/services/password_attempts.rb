# What the login page and the phone pairing share when counting attempts at the
# one house password. Each keeps its own limit per network; on top of both there
# is one budget for everybody, so many addresses together cannot guess without
# a ceiling.
#
# The network limits come first and stop the request there, and one network
# cannot reach LIMIT alone (50 logins and 5 pairings in a WINDOW): a single
# hostile address never locks the house out. Many can, for up to a WINDOW, and
# only for new sign-ins: whoever is already in stays in.
#
# Process-local like the other budgets (single Puma process on the Atlas).
module PasswordAttempts
  LIMIT = 60
  WINDOW = 15.minutes
  STORE = ActiveSupport::Cache::MemoryStore.new
  OPTIONS = { to: LIMIT, within: WINDOW, scope: :password_attempts, name: "house", store: STORE, by: -> { "everyone" } }.freeze

  # An IPv6 customer gets a whole /64 and can use a new address on every
  # request, so the network is what counts. IPv4 counts by address.
  def self.network(ip)
    address = IPAddr.new(ip.to_s).native
    address.ipv6? ? address.mask(64).to_s : address.to_s
  rescue IPAddr::Error
    ip.to_s
  end
end
