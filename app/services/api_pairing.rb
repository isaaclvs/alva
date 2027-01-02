# Pairing budget of the sync enrollment route.
#
# The store is process-local. The Atlas deployment runs a single Puma process (no
# WEB_CONCURRENCY); with several workers each process would keep its own
# budget, like SessionsController's login limit. Restarting the server clears
# the counters. The budget is per network (PasswordAttempts.network) of the IP
# resolved by Rails' trusted-proxy rules; PasswordAttempts caps all of them.
module ApiPairing
  LIMIT = 5
  WINDOW = 15.minutes
  RATE_LIMIT_SCOPE = :api_pairing
  RATE_LIMIT_STORE = ActiveSupport::Cache::MemoryStore.new
end
