require "test_helper"

class ThemeTest < ActionDispatch::IntegrationTest
  test "says the page is in Brazilian Portuguese, for screen readers and translators" do
    get root_path
    assert_select "html[lang='pt-BR']"
  end

  test "renders the dark theme by default" do
    get root_path
    assert_select "html[data-theme=dark]"
    assert_select "meta[name=theme-color][content='#09090B']"
    assert_select "button[data-controller=theme][aria-label='Tema claro']", count: 2
    assert_select "html[data-color=teal]"
  end

  test "pink color is per-device, persists with the theme, and uses pink dark metadata" do
    cookies[:color] = "pink"
    cookies[:theme] = "dark"
    get root_path
    assert_select 'html[data-color="pink"][data-theme="dark"]'
    assert_select "meta[name=theme-color][content='#151014']"
    assert_select "button[aria-label='Cor Rosa'][aria-pressed=true]", count: 2
  end

  test "renders the theme saved in the cookie" do
    cookies[:theme] = "light"
    get root_path
    assert_select "html[data-theme=light]"
    assert_select "meta[name=theme-color][content='#F4F4F5']"
    assert_select "button[data-controller=theme][aria-label='Tema escuro']", count: 2
  end

  test "falls back to dark for an unknown cookie value" do
    cookies[:theme] = "neon"
    get root_path
    assert_select "html[data-theme=dark]"
  end

  # The edge of a field is what shows where to type: 3:1 against every surface it
  # can sit on in the four palettes (WCAG 1.4.11), unlike the decorative --color-line.
  test "the field border reaches 3:1 on the surfaces in the four palettes" do
    css = Rails.root.join("app/assets/tailwind/application.css").read
    palettes = {
      "dark teal" => css[/@theme \{.*?\n\}/m],
      "light teal" => css[/html\[data-theme="light"\] \{.*?\n\}/m],
      "dark pink" => css[/html\[data-color="pink"\]:not\(\[data-theme="light"\]\) \{.*?\n\}/m],
      "light pink" => Rails.root.join("app/assets/tailwind/pink_light.css").read
    }
    token = ->(block, name) { block[/--color-#{name}:\s*(#\h{6})/, 1] }
    luminance = lambda do |hex|
      hex.delete("#").scan(/../).map { |pair| pair.hex / 255.0 }.map { |c| c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055)**2.4 }
        .then { |r, g, b| 0.2126 * r + 0.7152 * g + 0.0722 * b }
    end

    palettes.each do |name, block|
      field = token.call(block, "field-line")
      assert field, "#{name} has no --color-field-line"
      %w[canvas surface surface-2].each do |surface|
        background = token.call(block, surface) || token.call(palettes["dark teal"], surface)
        light, dark = [ luminance.call(field), luminance.call(background) ].minmax.reverse
        assert_operator (light + 0.05) / (dark + 0.05), :>=, 3.0, "#{name}: field border on #{surface}"
      end
    end
  end

  test "every text field draws its edge with the field border" do
    get root_path
    assert_select "input#list_search.border-field-line"
    assert_select "#list_item_form > div.border-field-line"
  end
end
