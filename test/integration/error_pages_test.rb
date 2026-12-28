require "test_helper"

# Rails serves these files as they are when it cannot answer: nothing else in
# the app can translate them.
class ErrorPagesTest < ActiveSupport::TestCase
  %w[400 404 406-unsupported-browser 422 500].each do |page|
    test "#{page} speaks Portuguese to the household" do
      html = Nokogiri::HTML5(Rails.public_path.join("#{page}.html").read)

      assert_equal "pt-BR", html.at_css("html")["lang"]
      assert_match(/\(#{page[0, 3]}\)\z/, html.title)
      assert_no_match(/\b(the|you|your|application)\b/i, html.at_css("main article").text)
    end
  end
end
