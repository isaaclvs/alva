require "test_helper"
require Rails.root.join("db/migrate/20261228120000_rekey_item_names").to_s

class RekeyItemNamesTest < ActiveSupport::TestCase
  setup do
    CatalogItem.delete_all
    @category = Category.create!(name: "Rekey A", position: 101)
    @other_category = Category.create!(name: "Rekey B", position: 102)
    @household = Household.create!(name: "Rekey")
  end

  test "separates emojis stored under the same unknown key" do
    apple = item("🍎", key: "?")
    bought = item("🥑", key: "?", status: :purchased)

    migrate

    assert_equal "🍎", apple.reload.normalized_name
    assert_equal "🥑", bought.reload.normalized_name
  end

  test "rows that trade keys do not trip the unique index" do
    first = item("🍎", key: "🥑")
    second = item("🥑", key: "🍎")

    migrate

    assert_equal [ "🍎", "🥑" ], [ first, second ].map { |row| row.reload.normalized_name }
  end

  test "a pending duplicate goes away with a tombstone and one new revision" do
    typo = item("far0fa", key: "far0fa")
    right = item("Farofa", key: "farofa")

    assert_difference -> { @household.reload.sync_revision }, 1 do
      migrate
    end

    assert_equal [ right ], @household.list_items.to_a
    tombstone = SyncTombstone.find_by!(public_id: typo.public_id)
    assert_equal [ "ListItem", @household.id, @household.sync_revision ],
      [ tombstone.record_type, tombstone.household_id, tombstone.revision ]
  end

  test "purchased and archived rows keep repeated names" do
    trip = @household.shopping_trips.create!(finished_at: Time.current)
    rows = [ item("Farofa", key: "farofa"), item("far0fa", key: "far0fa", status: :purchased),
      item("f4rofa", key: "f4rofa", status: :purchased, trip: trip) ]

    migrate

    assert_equal [ "farofa" ] * 3, rows.map { |row| row.reload.normalized_name }
  end

  test "a habit duplicated inside a household is merged, and other households are left alone" do
    kept = habit(@household, "Farofa", "farofa")
    habit(@household, "far0fa", "far0fa")
    elsewhere = habit(Household.create!(name: "Other"), "far0fa", "far0fa")

    migrate

    assert_equal [ kept ], @household.habitual_items.to_a
    assert_equal "farofa", elsewhere.reload.normalized_name
  end

  test "the dictionary keeps the category that was picked by hand" do
    seeded = catalog("Farofa", "farofa", @category, learned: false)
    catalog("far0fa", "far0fa", @other_category, learned: true)

    assert_difference -> { SyncScope.revision_for(SyncScope::DICTIONARY) }, 1 do
      migrate
    end

    assert_equal [ seeded ], CatalogItem.all.to_a
    assert_equal [ @other_category, true ], [ seeded.reload.category, seeded.learned ]
  end

  test "nothing is published when every key is already right" do
    item("Leite", key: "leite")
    catalog("Leite", "leite", @category, learned: false)

    assert_no_difference [ -> { @household.reload.sync_revision }, -> { SyncScope.revision_for(SyncScope::DICTIONARY) } ] do
      migrate
    end
  end

  private

  def migrate
    ActiveRecord::Migration.suppress_messages { RekeyItemNames.new.up }
  end

  # Built with a name of its own and then given the stored state under test.
  def item(name, key:, status: :pending, trip: nil)
    row = @household.list_items.create!(name: "tmp #{SecureRandom.hex(4)}", category: @category)
    row.update_columns(name: name, normalized_name: key, status: ListItem.statuses[status], shopping_trip_id: trip&.id)
    row
  end

  def habit(household, name, key)
    row = household.habitual_items.create!(name: "tmp #{SecureRandom.hex(4)}")
    row.update_columns(name: name, normalized_name: key)
    row
  end

  def catalog(name, key, category, learned:)
    row = CatalogItem.create!(name: "tmp #{SecureRandom.hex(4)}", category: category, learned: learned)
    row.update_columns(name: name, normalized_name: key)
    row
  end
end
