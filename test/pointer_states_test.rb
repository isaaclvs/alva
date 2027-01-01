require "test_helper"

# A hover is feedback for a pointer that is really there. On a touch screen it
# would stay on the control after the tap, so every `hover:` utility (and the
# hand-written hovers) has to sit behind `(hover: hover) and (pointer: fine)`:
# Tailwind's own variant only asks for `hover: hover`, which a phone with a
# mouse plugged in also meets.
class PointerStatesTest < ActiveSupport::TestCase
  CSS = Rails.root.join("app/assets/tailwind/application.css").read
  VIEWS = Dir[Rails.root.join("app/views/**/*.erb")]
  POINTER = "(hover: hover) and (pointer: fine)".freeze

  test "the hover variant is only for a fine pointer that can hover" do
    assert_includes CSS, "@custom-variant hover { @media #{POINTER}"
  end

  test "hand-written hover rules are inside the same media query" do
    code = CSS.gsub(%r{/\*.*?\*/}m, "")
    inside = code[/^@media #{Regexp.escape(POINTER)} \{.*?^\}/m]
    outside = code.sub(inside.to_s, "").sub(/^@custom-variant hover.*$/, "")

    assert_includes inside.to_s, ":hover"
    assert_no_match(/:hover/, outside)
  end

  test "views do not use group-hover, which the variant override does not cover" do
    offenders = VIEWS.select { |path| File.read(path).match?(/group-hover:/) }

    assert_empty offenders
  end
end
