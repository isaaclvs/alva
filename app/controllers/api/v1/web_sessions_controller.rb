module Api
  module V1
    # Opens the PWA's session for an installed app: the sync credential it
    # already holds buys the same cookie the login form gives, so the web pages
    # inside the app never ask for the password again. The cookie is bound to the
    # password digest, like the credential, so rotating the password ends both.
    class WebSessionsController < BaseController
      include ActionController::Cookies

      def create
        cookies.encrypted[HouseholdAccess::COOKIE] = HouseholdAccess.cookie(secure: request.ssl?)
        head :no_content
      end
    end
  end
end
