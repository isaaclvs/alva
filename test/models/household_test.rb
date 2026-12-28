require "test_helper"

class HouseholdTest < ActiveSupport::TestCase
  test "valid with a name" do
    assert households(:home).valid?
  end

  test "requires name" do
    household = Household.new(name: "")
    assert_not household.valid?
    assert_includes household.errors[:name], "can't be blank"
  end

  test "groups list items by category position, uncategorized last" do
    groups = households(:home).list_items_by_category
    assert_equal [ categories(:dairy), nil ], groups.map(&:first)
    assert_equal [ list_items(:milk) ], groups.first.last
  end

  test "lists pending items before purchased ones within a category" do
    household = households(:home)
    bread = household.list_items.create!(name: "Pão", category: categories(:dairy))
    list_items(:milk).toggle_purchased!

    dairy_items = household.list_items_by_category.to_h.fetch(categories(:dairy))
    assert_equal [ bread, list_items(:milk) ], dairy_items
  end

  test "sorts each status alphabetically without accents or case" do
    household = households(:home)
    category = categories(:dairy)
    names = [ "Zebra", "Água", "banana" ]
    names.each { |name| household.list_items.create!(name: name, category: category) }
    household.list_items.create!(name: "Abacate", category: category, status: :purchased)

    assert_equal [ "Água", "banana", "Leite", "Zebra", "Abacate" ],
      household.list_items_by_category.to_h.fetch(category).map(&:name)
  end

  test "finish_shopping! archives purchased items into a trip and keeps pending ones" do
    household = households(:home)
    purchased, pending = list_items(:detergent), list_items(:milk)

    freeze_time do
      trip = household.finish_shopping!

      assert_equal household, trip.household
      assert_equal Time.current, trip.finished_at
      assert_equal [ purchased ], trip.list_items.to_a
    end
    assert_equal [ pending ], household.list_items.on_list.to_a
    assert_nil pending.reload.shopping_trip
  end

  test "finish_shopping! with only: archives just those purchased items" do
    household = households(:home)
    later = household.list_items.create!(name: "Café").tap(&:toggle_purchased!)
    detergent = list_items(:detergent)

    trip = household.finish_shopping!(only: [ detergent.id, list_items(:milk).id ])

    assert_equal [ detergent ], trip.list_items.to_a, "a pending item is never archived"
    assert_nil later.reload.shopping_trip
    assert_nil household.finish_shopping!(only: [ list_items(:milk).id ]), "nothing purchased among them"
    assert_equal 1, household.shopping_trips.count
  end

  test "finish_shopping! keeps the archived item's history intact" do
    item = list_items(:detergent)
    purchased_at = item.purchased_at
    households(:home).finish_shopping!

    item.reload
    assert_equal "Detergente", item.name
    assert_equal purchased_at, item.purchased_at
    assert item.purchased?
    assert_includes households(:home).list_items.archived, item
  end

  test "finish_shopping! ignores items already archived by an earlier trip" do
    household = households(:home)
    first = household.finish_shopping!
    list_items(:milk).toggle_purchased!
    second = household.finish_shopping!

    assert_equal [ list_items(:detergent) ], first.list_items.to_a
    assert_equal [ list_items(:milk) ], second.list_items.to_a
  end

  test "finish_shopping! does nothing when nothing was purchased" do
    list_items(:detergent).toggle_purchased!

    assert_no_difference "ShoppingTrip.count" do
      assert_nil households(:home).finish_shopping!
    end
    assert_empty households(:home).list_items.archived
  end

  test "finish_shopping! only touches its own household" do
    other = Household.create!(name: "Outra")
    other_item = other.list_items.create!(name: "Arroz")
    other_item.toggle_purchased!
    households(:home).finish_shopping!

    assert_nil other_item.reload.shopping_trip
  end

  test "finish_shopping! lets an archived name be added again as pending" do
    household = households(:home)
    list_items(:milk).toggle_purchased!
    household.finish_shopping!

    new_milk = household.list_items.create!(name: "Leite")
    assert new_milk.pending?
    assert_nil new_milk.shopping_trip
    assert_equal 2, ListItem.where(name: "Leite").count
  end

  test "finish_shopping! broadcasts the list once" do
    streams = assert_list_broadcast households(:home) do
      households(:home).finish_shopping!
    end

    assert_not_includes streams[1].to_html, "Detergente"
    assert_includes streams[1].to_html, "Leite"
  end

  test "finish_shopping! broadcasts the new buy again suggestion" do
    streams = assert_list_broadcast households(:home) do
      households(:home).finish_shopping!
    end

    assert_includes streams[2].to_html, "Detergente"
    assert_includes streams[2].to_html, "Comprar de novo"
  end

  test "finish_shopping! doesn't broadcast when nothing was purchased" do
    list_items(:detergent).toggle_purchased!

    streams = capture_turbo_stream_broadcasts(households(:home)) do
      households(:home).finish_shopping!
    end
    assert_empty streams
  end

  test "list_items_by_category leaves out archived items" do
    household = households(:home)
    trip = household.shopping_trips.create!(finished_at: Time.current)
    list_items(:detergent).update_columns(shopping_trip_id: trip.id)

    assert_equal [ list_items(:milk) ], household.list_items_by_category.flat_map(&:last)
  end

  test "add_item creates a pending item" do
    household = households(:home)

    result = assert_difference("ListItem.count", 1) { household.add_item("Banana") }

    assert_equal :created, result.outcome
    assert result.item.persisted?
    assert_equal "Banana", result.item.name
    assert result.item.pending?
  end

  test "add_item reports a pending duplicate and returns the existing item" do
    result = assert_no_difference("ListItem.count") { households(:home).add_item("  LEITE ") }

    assert_equal :duplicate, result.outcome
    assert_equal list_items(:milk), result.item
  end

  test "add_item reports a blank name as invalid" do
    result = assert_no_difference("ListItem.count") { households(:home).add_item(" ") }

    assert_equal :invalid, result.outcome
    assert_not result.item.persisted?
    assert result.item.errors[:name].any?
  end

  test "add_item revives a purchased item instead of creating a row" do
    purchased = list_items(:detergent)

    result = assert_no_difference("ListItem.count") { households(:home).add_item("detergentes") }

    assert_equal :revived, result.outcome
    assert_equal purchased, result.item
    assert purchased.reload.pending?
    assert_nil purchased.purchased_at
  end

  test "add_item keeps the original name when reviving" do
    households(:home).add_item("DETERGENTE")

    assert_equal "Detergente", list_items(:detergent).reload.name
  end

  test "add_item revives the most recently purchased match" do
    household = households(:home)
    older = household.list_items.create!(name: "Arroz", status: :purchased, purchased_at: 3.days.ago)
    newer = household.list_items.create!(name: "arroz", status: :purchased, purchased_at: 1.hour.ago)

    result = household.add_item("Arroz")

    assert_equal newer, result.item
    assert newer.reload.pending?
    assert older.reload.purchased?
  end

  test "add_item puts a name in the category learned from a correction" do
    household = households(:home)
    tomato = household.add_item("Tomate cereja").item
    assert_equal categories(:other), tomato.category

    assert tomato.correct(name: tomato.name, category_id: categories(:produce).id)
    tomato.toggle_purchased!
    household.finish_shopping!

    [ "tomates cereja", "  TOMATE   CEREJA " ].each do |typed|
      result = household.add_item(typed)

      assert_equal :created, result.outcome
      assert_equal categories(:produce), result.item.category, typed
      result.item.destroy!
    end
  end

  test "add_item gives a revived item the category the dictionary has now" do
    household = households(:home)
    tomato = household.add_item("Tomate cereja").item
    tomato.toggle_purchased!
    ItemCategorizer.learn("Tomates cereja", categories(:produce))

    result = nil
    assert_list_broadcast(household) { result = household.add_item("tomate cereja") }

    assert_equal :revived, result.outcome
    assert_equal categories(:produce), tomato.reload.category
  end

  test "unticking a purchased item keeps its category" do
    tomato = households(:home).add_item("Tomate cereja").item
    tomato.toggle_purchased!
    ItemCategorizer.learn("Tomate cereja", categories(:produce))

    tomato.reload.toggle_purchased!

    assert_equal categories(:other), tomato.reload.category
  end

  test "batch_list_broadcasts holds back per-item broadcasts and broadcasts once at the end" do
    household = households(:home)

    assert_list_broadcast household do
      household.batch_list_broadcasts do
        household.list_items.create!(name: "Arroz")
        household.list_items.create!(name: "Feijão")
        list_items(:milk).destroy!
      end
    end
  end

  test "batch_list_broadcasts doesn't broadcast when nothing changed" do
    household = households(:home)

    streams = capture_turbo_stream_broadcasts(household) do
      household.batch_list_broadcasts { household.add_item("Leite") }
    end

    assert_empty streams
  end

  test "batch_list_broadcasts still broadcasts the changes made before an error" do
    household = households(:home)

    assert_list_broadcast household do
      assert_raises(RuntimeError) do
        household.batch_list_broadcasts do
          household.list_items.create!(name: "Arroz")
          raise "boom"
        end
      end
    end
  end

  test "broadcasts resume after a batch raised" do
    household = households(:home)
    assert_raises(RuntimeError) { household.batch_list_broadcasts { raise "boom" } }

    assert_list_broadcast(household) { household.list_items.create!(name: "Feijão") }
  end

  test "nested batch_list_broadcasts join the outer one" do
    household = households(:home)

    assert_list_broadcast household do
      household.batch_list_broadcasts do
        household.list_items.create!(name: "Arroz")
        household.batch_list_broadcasts { household.list_items.create!(name: "Feijão") }
      end
    end
  end

  test "batch_list_broadcasts returns the block's value" do
    assert_equal 42, households(:home).batch_list_broadcasts { 42 }
  end

  test "add_items adds each name with its category and keeps the order" do
    household = households(:home)

    results = household.add_items("Banana, pão; Coisa nova")

    assert_equal %i[created created created], results.map(&:outcome)
    assert_equal [ "Banana", "pão", "Coisa nova" ], results.map { |result| result.item.name }
    assert_equal categories(:produce), results.first.item.category
    assert_equal 3, household.list_items.pending.where(name: [ "Banana", "pão", "Coisa nova" ]).count
  end

  test "add_items reports a duplicate and a revived item next to a new one" do
    household = households(:home)

    results = household.add_items("leite, detergente, arroz")

    assert_equal %i[duplicate revived created], results.map(&:outcome)
    assert_equal list_items(:milk), results.first.item
    assert_equal list_items(:detergent), results.second.item
    assert list_items(:detergent).reload.pending?
  end

  test "add_items adds a name repeated in the text only once" do
    assert_difference -> { households(:home).list_items.count }, 1 do
      results = households(:home).add_items("Banana, banana, Bananas")
      assert_equal [ :created ], results.map(&:outcome)
    end
  end

  test "add_items treats a single name like add_item" do
    results = households(:home).add_items("  Banana ")

    assert_equal [ :created ], results.map(&:outcome)
    assert_equal "Banana", results.first.item.name
  end

  test "add_items with nothing typed is one invalid attempt" do
    [ "", "  ", " , ; " ].each do |text|
      results = households(:home).add_items(text)

      assert_equal [ :invalid ], results.map(&:outcome), text.inspect
      assert results.first.item.errors.of_kind?(:name, :blank)
    end
    assert_equal 2, households(:home).list_items.count
  end

  test "add_items cuts a pasted name at the same limit the row validates" do
    text = "x" * 101 + ", pão"

    assert_difference -> { households(:home).list_items.count }, 2 do
      results = households(:home).add_items(text)

      assert_equal [ :created, :created ], results.map(&:outcome)
    end
    assert_equal [ "x" * ListItem::MAX_NAME_LENGTH, "pão" ], households(:home).list_items.on_list.order(:id).last(2).map(&:name)
  end

  test "names sent by the habits panel or the history get the same cut" do
    longest = "y" * ListItem::MAX_NAME_LENGTH
    results = households(:home).add_item_names([ "y" * 101, "  " ])

    assert_equal [ :created, :invalid ], results.map(&:outcome)
    assert_equal longest, results.first.item.name
    assert results.last.item.errors.of_kind?(:name, :blank)
  end

  test "add_items broadcasts the list once for the whole batch" do
    assert_list_broadcast households(:home) do
      households(:home).add_items("Banana, Leite, Detergente, Arroz, Feijão")
    end
  end

  test "add_items doesn't broadcast when every name is a duplicate" do
    streams = capture_turbo_stream_broadcasts(households(:home)) do
      households(:home).add_items("Leite")
    end

    assert_empty streams
  end

  test "add_items keeps at most 30 names" do
    results = households(:home).add_items((1..40).map { |n| "item #{n}" }.join(","))

    assert_equal 30, results.size
  end

  test "add_item broadcasts the list once when reviving" do
    assert_list_broadcast households(:home) do
      households(:home).add_item("Detergente")
    end
  end

  test "add_item prefers the pending duplicate over a purchased match" do
    household = households(:home)
    # insert! skips the pending-duplicate validation, which doesn't look at the new item's status.
    ListItem.insert!({ name: "Leite", normalized_name: "leite", household_id: household.id,
      status: 1, purchased_at: 1.hour.ago, public_id: SecureRandom.uuid })

    result = household.add_item("Leite")

    assert_equal :duplicate, result.outcome
    assert_equal list_items(:milk), result.item
  end

  def removed_snapshot(item)
    ListItemSnapshot.load(ListItemSnapshot.dump(item)).tap { item.destroy! }
  end

  test "restore_item brings a removed item back exactly as it was" do
    household = households(:home)
    original = household.list_items.create!(name: "Pão", category: categories(:dairy), status: :purchased,
      purchased_at: 2.hours.ago, created_at: 3.days.ago)
    attributes = original.reload.attributes.except("updated_at", "lock_version")

    restored = household.restore_item(removed_snapshot(original))

    assert_equal attributes, restored.reload.attributes.except("updated_at", "lock_version")
  end

  test "restore_item gives the item a version it never had" do
    household = households(:home)
    original = household.list_items.create!(name: "Pão")
    original.toggle_purchased!
    version = original.reload.lock_version
    assert_operator version, :>, 0

    restored = household.restore_item(removed_snapshot(original))

    assert_equal version + 1, restored.reload.lock_version
    restored.toggle_purchased!
    assert_equal version + 2, restored.reload.lock_version
  end

  test "restore_item accepts a snapshot signed before lock_version travelled along" do
    snapshot = removed_snapshot(list_items(:milk)).except("lock_version")

    assert_equal 1, households(:home).restore_item(snapshot).reload.lock_version
  end

  test "restore_item gives the item back its public_id" do
    household = households(:home)
    original = list_items(:milk)

    restored = household.restore_item(removed_snapshot(original))

    assert_equal original.public_id, restored.public_id
  end

  test "restore_item accepts a snapshot signed before public_id existed" do
    household = households(:home)
    original = household.list_items.create!(name: "Pão")
    snapshot = removed_snapshot(original).except("public_id")

    restored = household.restore_item(snapshot)

    assert_equal original.id, restored.id
    assert restored.public_id.present?
    assert_not_equal original.public_id, restored.public_id
  end

  test "restore_item keeps alphabetical ordering" do
    household = households(:home)
    first = household.list_items.create!(name: "Queijo", category: categories(:dairy), created_at: 2.days.ago)
    household.list_items.create!(name: "Iogurte", category: categories(:dairy))

    household.restore_item(removed_snapshot(first))

    names = household.list_items_by_category.to_h.fetch(categories(:dairy)).map(&:name)
    assert_equal %w[Iogurte Leite Queijo], names
  end

  test "restore_item broadcasts the list once" do
    snapshot = removed_snapshot(list_items(:milk))

    assert_list_broadcast(households(:home)) { households(:home).restore_item(snapshot) }
  end

  test "restore_item does nothing when a pending item with the same name is on the list" do
    household = households(:home)
    snapshot = removed_snapshot(list_items(:milk))
    readded = household.list_items.create!(name: "leite")

    assert_no_difference "ListItem.count" do
      assert_nil household.restore_item(snapshot)
    end
    assert_equal [ readded ], household.list_items.on_list.pending.to_a
  end

  test "restore_item does nothing when the item is already back" do
    household = households(:home)
    snapshot = ListItemSnapshot.load(ListItemSnapshot.dump(list_items(:milk)))

    assert_no_difference "ListItem.count" do
      assert_nil household.restore_item(snapshot)
    end
  end

  test "restore_item ignores a snapshot from another household" do
    other = Household.create!(name: "Outra")
    snapshot = removed_snapshot(list_items(:milk))

    assert_no_difference "ListItem.count" do
      assert_nil other.restore_item(snapshot)
    end
  end

  test "undo_shopping! puts the trip's items back as they were and deletes the trip" do
    household = households(:home)
    purchased = list_items(:detergent)
    purchased_at = purchased.purchased_at
    trip = household.finish_shopping!

    assert_difference "ShoppingTrip.count", -1 do
      assert household.undo_shopping!(trip)
    end

    purchased.reload
    assert_nil purchased.shopping_trip_id
    assert purchased.purchased?
    assert_equal purchased_at, purchased.purchased_at
    assert_not ShoppingTrip.exists?(trip.id)
    assert_includes household.list_items.on_list, purchased
  end

  test "undo_shopping! leaves pending items and older trips alone" do
    household = households(:home)
    older = household.shopping_trips.create!(finished_at: 1.week.ago)
    old_item = household.list_items.create!(name: "Sabão", status: :purchased, purchased_at: 1.week.ago, shopping_trip: older)
    trip = household.finish_shopping!

    assert household.undo_shopping!(trip)

    assert_equal older, old_item.reload.shopping_trip
    assert_nil list_items(:milk).reload.shopping_trip_id
    assert list_items(:milk).pending?
  end

  test "undo_shopping! does not duplicate an item added again after the trip" do
    household = households(:home)
    archived_id = list_items(:detergent).id
    trip = household.finish_shopping!
    readded = household.add_item("detergente").item

    assert household.undo_shopping!(trip)

    assert_equal [ readded ], household.list_items.on_list.where(name: [ "Detergente", "detergente" ]).to_a
    assert readded.reload.pending?
    assert_not ListItem.exists?(archived_id)
  end

  test "undo_shopping! tells on_dropped which archived copies stay behind which items" do
    household = households(:home)
    archived = list_items(:detergent)
    trip = household.finish_shopping!
    readded = household.add_item("detergente").item
    seen = nil

    assert household.undo_shopping!(trip, on_dropped: ->(pairs) { seen = pairs.map { |dropped, kept| [ dropped.id, kept.id ] } })

    assert_equal [ [ archived.id, readded.id ] ], seen
  end

  test "undo_shopping! only undoes the most recent trip" do
    household = households(:home)
    older = household.finish_shopping!
    household.list_items.create!(name: "Arroz", status: :purchased, purchased_at: Time.current)
    latest = household.finish_shopping!

    assert_no_difference "ShoppingTrip.count" do
      assert_not household.undo_shopping!(older)
    end
    assert_equal older, list_items(:detergent).reload.shopping_trip
    assert household.undo_shopping!(latest)
    assert household.undo_shopping!(older)
  end

  test "undo_shopping! ignores a trip of another household" do
    other = Household.create!(name: "Outra")
    trip = other.shopping_trips.create!(finished_at: Time.current)

    assert_not households(:home).undo_shopping!(trip)
    assert ShoppingTrip.exists?(trip.id)
  end

  test "undo_shopping! broadcasts the list once" do
    trip = households(:home).finish_shopping!

    assert_list_broadcast(households(:home)) { households(:home).undo_shopping!(trip) }
  end

  test "finish_shopping! inside a transaction announces nothing until it commits" do
    household = households(:home)

    streams = capture_turbo_stream_broadcasts(household) do
      Household.transaction do
        household.finish_shopping!
        assert_empty broadcasts(stream_name_from(household)), "nothing may be broadcast before the commit"
      end
    end

    assert_equal 5, streams.size
  end

  test "finish_shopping! rolled back by an outer transaction never broadcasts the reverted state" do
    household = households(:home)

    streams = capture_turbo_stream_broadcasts(household) do
      Household.transaction do
        household.finish_shopping!
        raise ActiveRecord::Rollback
      end
    end

    assert_empty streams
    assert_empty ShoppingTrip.where(household: household)
    assert list_items(:detergent).reload.shopping_trip_id.nil?
  end

  test "undo_shopping! rolled back by an outer transaction never broadcasts the reverted state" do
    household = households(:home)
    trip = household.finish_shopping!

    streams = capture_turbo_stream_broadcasts(household) do
      Household.transaction do
        household.undo_shopping!(trip)
        raise ActiveRecord::Rollback
      end
    end

    assert_empty streams
    assert ShoppingTrip.exists?(trip.id)
  end
end
