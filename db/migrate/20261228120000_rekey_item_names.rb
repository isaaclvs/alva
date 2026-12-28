# TextNormalizer changed twice since the stored keys were written: a look-alike
# digit inside a word is read as a letter ("far0fa" → "farofa") and characters
# without a transliteration are kept instead of becoming "?" (🍎 and 🥑 were the
# same item). Keys stored with the old rules would no longer match what users
# type.
#
# Two rows can end up with the same key. The one that already had it stays,
# otherwise the oldest, and the other is removed as a duplicate, with a
# tombstone where the phones need to know.
class RekeyItemNames < ActiveRecord::Migration[8.1]
  class CatalogItem < ActiveRecord::Base; end
  class HabitualItem < ActiveRecord::Base; end
  class ListItem < ActiveRecord::Base; end
  class Household < ActiveRecord::Base; end
  class SyncScope < ActiveRecord::Base; end
  class SyncTombstone < ActiveRecord::Base; end

  def up
    @changed_households = Set.new
    @dropped = []

    dictionary_changed = rekey_unique(CatalogItem.all, []) { |kept, duplicate| keep_learned_category(kept, duplicate) }.any?

    habits = rekey_unique(HabitualItem.all, [ :household_id ]) { |_, duplicate| drop(duplicate, "HabitualItem") }
    pending = ListItem.where(status: 0, shopping_trip_id: nil)
    items = rekey_unique(pending, [ :household_id ]) { |_, duplicate| drop(duplicate, "ListItem") }
    # Purchased and archived rows may repeat a name.
    items += outdated(ListItem.all).each { |item, key| item.update_columns(normalized_name: key) }.map(&:first)

    @changed_households.merge((habits + items).map(&:household_id))
    publish(dictionary_changed)
  end

  def down
    raise ActiveRecord::IrreversibleMigration
  end

  private

  def outdated(scope)
    scope.order(:id).filter_map do |row|
      key = TextNormalizer.call(row.name)
      [ row, key ] unless row.normalized_name == key
    end
  end

  # Yields (kept, duplicate) before removing a duplicate. Returns the rows
  # whose key changed.
  def rekey_unique(scope, within)
    changes = outdated(scope)
    # Out of the way first, so a key that another row is about to leave is free.
    changes.each { |row, _| row.update_columns(normalized_name: "rekey:#{row.id}:#{row.public_id}") }

    changes.each do |row, key|
      kept = scope.find_by(row.attributes.slice(*within.map(&:to_s)).merge("normalized_name" => key))
      if kept
        yield kept, row
        row.delete
      else
        row.update_columns(normalized_name: key)
      end
    end
    changes.map(&:first)
  end

  # A category picked by hand wins over one that came from the seed.
  def keep_learned_category(kept, duplicate)
    return if kept.learned || !duplicate.learned

    kept.update_columns(category_id: duplicate.category_id, learned: true, updated_at: Time.current)
  end

  def drop(row, record_type)
    @dropped << { record_type: record_type, public_id: row.public_id, household_id: row.household_id }
  end

  # The snapshot carries the keys, so the phones have to fetch it again. The
  # dictionary is shared: its change reaches every household.
  def publish(dictionary_changed)
    if dictionary_changed
      dictionary = SyncScope.find_or_create_by!(name: "dictionary")
      dictionary.update!(revision: dictionary.revision + 1)
    end

    households = dictionary_changed ? Household.all : Household.where(id: @changed_households.to_a)
    households.update_all("sync_revision = sync_revision + 1")

    @dropped.each do |attributes|
      revision = Household.where(id: attributes[:household_id]).pick(:sync_revision)
      SyncTombstone.find_or_initialize_by(public_id: attributes[:public_id])
        .update!(**attributes, scope: "household", revision: revision)
    end
  end
end
