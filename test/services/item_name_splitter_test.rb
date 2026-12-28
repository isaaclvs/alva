require "test_helper"

class ItemNameSplitterTest < ActiveSupport::TestCase
  test "keeps a single name as is" do
    assert_equal [ "Leite" ], ItemNameSplitter.call("Leite")
    assert_equal [ "Leite integral" ], ItemNameSplitter.call("Leite integral")
  end

  test "splits on commas, semicolons and newlines" do
    assert_equal %w[leite pão ovos arroz], ItemNameSplitter.call("leite, pão; ovos\narroz")
  end

  test "strips each part and ignores blank ones" do
    assert_equal %w[leite ovos], ItemNameSplitter.call("  leite ,, ; \n ovos  ,")
  end

  test "nothing usable gives no names" do
    assert_equal [], ItemNameSplitter.call(" , ;\n")
    assert_equal [], ItemNameSplitter.call("")
    assert_equal [], ItemNameSplitter.call(nil)
  end

  test "drops repeats within the text, keeping the first spelling" do
    assert_equal [ "Leite", "Pão" ], ItemNameSplitter.call("Leite, leite, LEITES, Pão, pães, pao")
  end

  test "keeps at most 30 names" do
    names = ItemNameSplitter.call((1..40).map { |n| "item #{n}" }.join(", "))

    assert_equal 30, names.size
    assert_equal "item 1", names.first
    assert_equal "item 30", names.last
  end

  test "repeats don't count against the cap" do
    text = ([ "leite" ] * 20 + (1..30).map { |n| "item #{n}" }).join(";")

    assert_equal 30, ItemNameSplitter.call(text).size
  end

  test "cuts each name at the model's limit, before dropping repeats" do
    longest = "x" * ItemNameSplitter::MAX_NAME_LENGTH

    assert_equal [ longest ], ItemNameSplitter.call("x" * 101)
    assert_equal [ longest, "pão" ], ItemNameSplitter.call("x" * 101 + ", pão")
    assert_equal [ longest ], ItemNameSplitter.call("x" * 101 + ", " + longest)
  end

  test "the limit is the one ListItem validates" do
    assert_equal ListItem::MAX_NAME_LENGTH, ItemNameSplitter::MAX_NAME_LENGTH
  end

  test "a cut that lands on a space strips it" do
    assert_equal [ "x" * 99 ], ItemNameSplitter.call("x" * 99 + " y")
  end

  test "a part cut down to whitespace only gives no name" do
    # No-break spaces survive strip/blank? until the cut, then leave nothing:
    # the real character sits past the limit, so the cut keeps only spaces.
    part = "\u00A0" * ItemNameSplitter::MAX_NAME_LENGTH + "a"

    assert_nil ItemNameSplitter.clean(part)
    assert_equal [], ItemNameSplitter.call(part)
  end

  test "rest is empty up to 30 names and holds what comes after them" do
    assert_equal "", ItemNameSplitter.rest((1..30).map { |n| "item #{n}" }.join(", "))
    assert_equal "item 31", ItemNameSplitter.rest((1..31).map { |n| "item #{n}" }.join(", "))
    assert_equal "item 31, item 32", ItemNameSplitter.rest((1..32).map { |n| "item #{n}" }.join("\n"))
  end
end
