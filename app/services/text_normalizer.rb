# Turns an item name into the key used for matching (categorization and
# duplicate detection): no accents, lowercase, single spaces, look-alike digits
# read as letters, and each word reduced to a singular-ish stem so "Bananas"
# matches "Banana" and "Pães" matches "Pão".
#
# The stem only needs to be the same for the singular and plural forms of a
# word, not a real Portuguese word: "vinagre" and "vinagres" both become
# "vinagr".
class TextNormalizer
  # Applied in order; the first matching rule wins. Words shorter than
  # MIN_STEM_LENGTH are left alone ("gas", "sal").
  PLURAL_RULES = [
    [ /(oes|aes|aos)\z/, "ao" ], # limões, pães, irmãos → limão, pão, irmão
    [ /ais\z/, "al" ],            # cereais → cereal
    [ /eis\z/, "el" ],            # papéis, pastéis → papel, pastel
    [ /ns\z/, "m" ],              # bombons → bombom
    [ /s\z/, "" ]                 # bananas, ovos → banana, ovo
  ].freeze

  MIN_STEM_LENGTH = 4

  # Marks that never make a different product: a combining accent typed as its
  # own character ("a" + "\u0303") and the variation selectors some keyboards
  # put after an emoji (🌶 and 🌶️).
  IGNORED_MARKS = /[\u0300-\u036f\ufe0e\ufe0f]/

  # Someone typing on a phone reaches a digit for a letter inside a word:
  # "far0fa", "b4n4na", "l3ite". A digit is read that way only when it has a
  # letter right before it and another letter right after it. A digit at either
  # edge of the word, or next to punctuation, keeps its meaning: "leite 0%",
  # "coca 2l", "500g", "7up", "vitamina b12", "vitamina d3", "omega3" and "v8"
  # are untouched. 2, 6, 8 and 9 have no look-alike letter and always stay.
  DIGIT_LOOKALIKES = { "0" => "o", "1" => "i", "3" => "e", "4" => "a", "5" => "s", "7" => "t" }.freeze

  def self.call(text)
    plain(text).split(" ").map { |word| stem(word) }.join(" ")
  end

  # The same text without accents, case or extra spaces, but not stemmed:
  # what to sort names by so "Água" sits with "agua" and before "Banana".
  def self.plain(text)
    fold_lookalike_digits(transliterate(text.to_s).downcase.squish)
  end

  # I18n.transliterate turns every character it does not know into "?", which
  # made 🍎 and 🥑 the same item. Those characters stay as they are.
  def self.transliterate(text)
    text.gsub(IGNORED_MARKS, "").gsub(/[^\x00-\x7f]/) { |char| I18n.transliterate(char, replacement: char) }
  end
  private_class_method :transliterate

  def self.fold_lookalike_digits(text)
    text.split(" ").map { |word| fold_word(word) }.join(" ")
  end
  private_class_method :fold_lookalike_digits

  def self.fold_word(word)
    chars = word.chars
    chars.each_with_index.map do |char, index|
      lookalike = DIGIT_LOOKALIKES[char]
      next char if lookalike.nil? || index.zero?

      previous = chars[index - 1]
      following = chars[index + 1]
      next char unless previous.match?(/[a-z]/) && following&.match?(/[a-z]/)

      lookalike
    end.join
  end
  private_class_method :fold_word

  def self.stem(word)
    return word if word.length < MIN_STEM_LENGTH

    pattern, replacement = PLURAL_RULES.find { |rule_pattern, _| word.match?(rule_pattern) }
    word = word.sub(pattern, replacement) if pattern
    # "flores" → "flore" must meet "flor", and "vinagre" must meet "vinagres".
    word.sub(/(?<=[rz])e\z/, "")
  end
  private_class_method :stem
end
