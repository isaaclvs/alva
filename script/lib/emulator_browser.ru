# The Rails of script/android_rails_release_check. Rails refuses browsers older than Chrome 120, and the web view of the
# emulator image is never updated like a phone's is. The pages themselves work there, so this throwaway server reads a
# newer version in the address it gets. The instrumented tests do the same from their side (RailsShellTest).
require_relative "../../config/environment"

class EmulatorBrowser
  def initialize(app) = @app = app

  def call(env)
    agent = env["HTTP_USER_AGENT"]
    env["HTTP_USER_AGENT"] = agent.sub(/Chrome\/(\d+)/) { "Chrome/#{[ $1.to_i, 120 ].max}" } if agent
    @app.call(env)
  end
end

use EmulatorBrowser
run Rails.application
