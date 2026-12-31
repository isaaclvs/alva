require "test_helper"

class ListItemsControllerTest < ActionDispatch::IntegrationTest
  test "index groups items by category" do
    get root_path
    assert_response :success
    assert_select "#category_#{categories(:dairy).id}", text: /Leite/
    assert_select "#uncategorized", text: /Detergente/
  end

  test "create adds a categorized item via turbo stream" do
    assert_difference "ListItem.count", 1 do
      post list_items_path, params: { list_item: { name: "Banana" } }, as: :turbo_stream
    end
    assert_response :success
    assert_equal categories(:produce), ListItem.last.category
    assert_equal households(:home), ListItem.last.household
  end

  test "index offers catalog and household names in a datalist linked to the add field" do
    get root_path
    assert_select "input#list_item_name[list=list_item_name_suggestions]"
    assert_select "datalist#list_item_name_suggestions option[value=Leite]", count: 1
    assert_select "datalist#list_item_name_suggestions option[value=Banana]", count: 1
    assert_select "datalist#list_item_name_suggestions option[value=Detergente]", count: 1
  end

  test "create refreshes the datalist with the new name, once" do
    post list_items_path, params: { list_item: { name: "Coisa nova" } }, as: :turbo_stream

    assert_select "turbo-stream[action=replace][target=list_item_form] datalist#list_item_name_suggestions" do
      assert_select "option[value='Coisa nova']", count: 1
      assert_select "option[value=Leite]", count: 1
    end
  end

  test "the form keeps its datalist when the item is a duplicate" do
    post list_items_path, params: { list_item: { name: "leite" } }, as: :turbo_stream

    assert_select "turbo-stream[target=list_item_form] datalist#list_item_name_suggestions option[value=Leite]", count: 1
  end

  test "the form keeps its datalist when the item is invalid" do
    post list_items_path, params: { list_item: { name: "" } }, as: :turbo_stream

    assert_response :unprocessable_entity
    assert_select "turbo-stream[target=list_item_form] datalist#list_item_name_suggestions option[value=Leite]", count: 1
  end

  test "index as turbo stream refreshes the summary and the list" do
    get root_path, as: :turbo_stream
    assert_response :success
    assert_select "turbo-stream[action=replace][target=list_summary]"
    assert_select "turbo-stream[action=replace][target=list_items]", text: /Leite/
    assert_select "turbo-stream[action=replace][target=habitual_items_list]"
  end

  test "index offers archived items to buy again and nothing without history" do
    get root_path
    assert_select "#add_screen #buy_again", count: 1
    assert_select "#buy_again button", count: 0

    list_items(:detergent).update_columns(shopping_trip_id: households(:home).shopping_trips.create!(finished_at: 1.day.ago).id)
    get root_path
    assert_select "#add_screen #buy_again form[action='#{list_items_path}'] button", text: /Detergente/
    assert_select "#add_screen #buy_again input[name='list_item[name]'][value=Detergente]"
  end

  test "index as turbo stream refreshes the buy again chips" do
    get root_path, as: :turbo_stream
    assert_select "turbo-stream[action=replace][target=buy_again]"
  end

  test "create drops the added name from the buy again chips" do
    list_items(:detergent).update_columns(shopping_trip_id: households(:home).shopping_trips.create!(finished_at: 1.day.ago).id)

    post list_items_path, params: { list_item: { name: "Detergente" } }, as: :turbo_stream

    assert_select "turbo-stream[action=replace][target=buy_again]"
    assert_select "turbo-stream[target=buy_again] button", count: 0
  end

  test "destroy removes the item and refreshes the list" do
    assert_difference "ListItem.count", -1 do
      delete list_item_path(list_items(:milk)), as: :turbo_stream
    end
    assert_response :success
    assert_select "turbo-stream[target=list_items]"
  end

  test "destroy answers with an undo toast, not in the broadcast" do
    streams = assert_list_broadcast(households(:home)) do
      delete list_item_path(list_items(:milk)), as: :turbo_stream
    end

    assert_select "turbo-stream[action=update][target=toast]" do
      assert_select "[role=status][data-controller=toast]", text: /Leite removido/
      assert_select "form[action='#{restore_list_items_path}'] button", text: "Desfazer"
      assert_select "form[action='#{restore_list_items_path}'] input[name=token]"
    end
    assert_empty streams.select { |stream| stream["target"] == "toast" }
  end

  test "restore puts the removed item back exactly where it was" do
    milk = list_items(:milk)
    attributes = milk.attributes.except("updated_at", "lock_version")
    delete list_item_path(milk), as: :turbo_stream
    token = css_select("form[action='#{restore_list_items_path}'] input[name=token]").first["value"]

    assert_list_broadcast households(:home) do
      assert_difference "ListItem.count", 1 do
        post restore_list_items_path, params: { token: token }, as: :turbo_stream
      end
    end

    assert_response :success
    assert_equal attributes, ListItem.find(milk.id).attributes.except("updated_at", "lock_version")
    assert_select "turbo-stream[target=list_items]", text: /Leite/
    assert_select "turbo-stream[action=update][target=toast]"
    assert_select "[role=status]", count: 0
  end

  test "restore twice, or after the name was added again, adds nothing" do
    token = ListItemSnapshot.dump(list_items(:milk))
    list_items(:milk).destroy!

    post restore_list_items_path, params: { token: token }, as: :turbo_stream
    assert_no_difference "ListItem.count" do
      post restore_list_items_path, params: { token: token }, as: :turbo_stream
    end
    assert_response :success

    ListItem.find(list_items(:milk).id).destroy!
    households(:home).list_items.create!(name: "leite")
    assert_no_difference "ListItem.count" do
      post restore_list_items_path, params: { token: token }, as: :turbo_stream
    end
    assert_response :success
  end

  test "restore rejects tampered, expired and missing tokens" do
    token = ListItemSnapshot.dump(list_items(:milk))
    list_items(:milk).destroy!

    assert_no_difference "ListItem.count" do
      post restore_list_items_path, params: { token: token.sub(/.\z/) { |c| c == "a" ? "b" : "a" } }, as: :turbo_stream
      assert_response :not_found
      post restore_list_items_path, params: { token: "nonsense" }, as: :turbo_stream
      assert_response :not_found
      post restore_list_items_path, as: :turbo_stream
      assert_response :not_found
      post restore_list_items_path, params: { token: { name: "Leite" } }, as: :turbo_stream
      assert_response :not_found
      travel(ListItemSnapshot::EXPIRES_IN + 1.second) do
        post restore_list_items_path, params: { token: token }, as: :turbo_stream
        assert_response :not_found
      end
    end
  end

  test "restore rejects a snapshot of another household" do
    other = Household.create!(name: "Outra")
    token = ListItemSnapshot.dump(other.list_items.create!(name: "Arroz").tap(&:destroy!))

    assert_no_difference "ListItem.count" do
      post restore_list_items_path, params: { token: token }, as: :turbo_stream
    end
    assert_response :not_found
  end

  test "destroy only finds items of the current household" do
    other = Household.create!(name: "Outra").list_items.create!(name: "Arroz")

    delete list_item_path(other), as: :turbo_stream
    assert_response :not_found
    assert ListItem.exists?(other.id)
  end

  test "toggle and destroy resync with a notice for archived items" do
    trip = households(:home).shopping_trips.create!(finished_at: Time.current)
    archived = list_items(:detergent)
    archived.update_columns(shopping_trip_id: trip.id)

    patch toggle_list_item_path(archived), as: :turbo_stream
    assert_response :conflict
    assert_includes response.media_type, "turbo-stream"
    assert_includes response.body, "A lista mudou em outro aparelho"
    delete list_item_path(archived), as: :turbo_stream
    assert_response :conflict
    assert_includes response.body, "A lista mudou em outro aparelho"
    assert ListItem.exists?(archived.id)
  end

  test "a late removal from just added says the item is gone and drops the row" do
    item = list_items(:detergent)
    recent = ActionView::RecordIdentifier.dom_id(item, :recent)
    households(:home).finish_shopping!

    delete list_item_path(item), params: { from: "recent" }, as: :turbo_stream

    assert_response :conflict
    assert_select "turbo-stream[target=toast]", text: "Este item não está mais na lista."
    assert_select "turbo-stream[action=remove][target=#{recent}]"
    assert_not_includes response.body, "outro aparelho"
    assert ListItem.exists?(item.id)
  end

  test "a mutation from a stale row version resyncs without changing the item" do
    item = list_items(:milk)
    stale_version = item.lock_version
    item.toggle_purchased!

    patch toggle_list_item_path(item), params: { lock_version: stale_version }, as: :turbo_stream

    assert_response :conflict
    assert_includes response.body, "A lista mudou em outro aparelho"
    assert item.reload.purchased?
  end

  test "a stale correction and removal do not overwrite or delete a changed row" do
    item = households(:home).list_items.create!(name: "Bananna")
    stale_version = item.lock_version
    item.update!(name: "Banana nova")

    patch list_item_path(item), params: {
      list_item: { name: "Banana antiga", category_id: item.category_id, lock_version: stale_version }
    }, as: :turbo_stream
    assert_response :conflict
    assert_equal "Banana nova", item.reload.name

    delete list_item_path(item), params: { lock_version: stale_version }, as: :turbo_stream
    assert_response :conflict
    assert ListItem.exists?(item.id)
  end

  test "a malformed item id responds with a stale-list refresh" do
    patch toggle_list_item_path("not-a-number"), as: :turbo_stream

    assert_response :conflict
    assert_includes response.body, "A lista mudou em outro aparelho"
  end

  test "index subscribes to the household stream" do
    get root_path
    assert_select "turbo-cable-stream-source[signed-stream-name]"
  end

  test "create broadcasts to the household stream" do
    assert_list_broadcast households(:home) do
      post list_items_path, params: { list_item: { name: "Arroz" } }, as: :turbo_stream
    end
  end

  test "create confirms the added item only to this device, in the add feedback" do
    streams = capture_turbo_stream_broadcasts(households(:home)) do
      post list_items_path, params: { list_item: { name: "Banana" } }, as: :turbo_stream
    end

    assert_select "turbo-stream[action=update][target=add_feedback] .text-accent-strong", text: "Banana adicionado em Hortifruti"
    assert_select "turbo-stream[action=replace][target=list_item_form] input#list_item_name[autofocus]"
    assert_select "turbo-stream[action=replace][target=list_counter] #list_counter", text: /\A2/
    assert streams.none? { |stream| stream["target"] == "add_feedback" }
    assert_not_includes streams.map(&:to_html).join, "adicionado em"
  end

  test "create shows what was just added, with a category picker, only to this device" do
    streams = capture_turbo_stream_broadcasts(households(:home)) do
      post list_items_path, params: { list_item: { name: "Banana" } }, as: :turbo_stream
    end

    banana = ListItem.find_by!(name: "Banana")
    assert_select "turbo-stream[action=prepend][target=recent_adds_list]" do
      assert_select "li##{ActionView::RecordIdentifier.dom_id(banana, :recent)}", text: /Banana/
      assert_select "form[action='#{list_item_path(banana)}'] input[name=from][value=recent]"
      assert_select "select[name='list_item[category_id]'] option[selected][value=?]", categories(:produce).id.to_s
    end
    assert streams.none? { |stream| stream["target"].in?(%w[recent_adds recent_adds_list]) }
  end

  test "an unknown name lands in Outros and its picker asks for a look" do
    post list_items_path, params: { list_item: { name: "Tahine" } }, as: :turbo_stream

    assert_select "turbo-stream[target=recent_adds_list] select.border-warn"
  end

  test "a name this add created can be taken back on the spot" do
    post list_items_path, params: { list_item: { name: "Tahine" } }, as: :turbo_stream
    tahine = ListItem.find_by!(name: "Tahine")

    assert_select "turbo-stream[target=recent_adds_list] li" do
      assert_select "form[action='#{list_item_path(tahine)}'] input[name=_method][value=delete]"
      assert_select "form[action='#{list_item_path(tahine)}'] input[name=from][value=recent]"
      assert_select "button[aria-label='Remover Tahine']", text: "×"
    end
  end

  test "a revived name offers no removal: it is a bought item that came back" do
    post list_items_path, params: { list_item: { name: "Detergente" } }, as: :turbo_stream
    detergent = list_items(:detergent)

    assert_select "turbo-stream[target=recent_adds_list] li##{ActionView::RecordIdentifier.dom_id(detergent, :recent)}" do
      assert_select "button[aria-label='Remover Detergente']", count: 0
    end
    assert_select "turbo-stream[target=recent_adds_list] input[name=from][value=recent]"
  end

  test "removing from just added drops the row and undoing puts it back with its removal" do
    post list_items_path, params: { list_item: { name: "Tahine" } }, as: :turbo_stream
    tahine = ListItem.find_by!(name: "Tahine")
    row = ActionView::RecordIdentifier.dom_id(tahine, :recent)
    version = tahine.lock_version

    delete list_item_path(tahine), params: { lock_version: version, from: "recent" }, as: :turbo_stream

    assert_response :success
    assert_select "turbo-stream[action=remove][target=#{row}]"
    token = css_select("form[action='#{restore_list_items_path}'] input[name=token]").first["value"]
    assert_select "form[action='#{restore_list_items_path}'] input[name=from][value=recent]"
    assert_select "form[action='#{restore_list_items_path}'] button", text: "Desfazer"

    post restore_list_items_path, params: { token: token, from: "recent" }, as: :turbo_stream

    assert_select "turbo-stream[action=prepend][target=recent_adds_list] li##{row}" do
      assert_select "button[aria-label='Remover Tahine']", text: "×"
    end
    assert_select "turbo-stream[action=update][target=toast] [role=status]", count: 0
  end

  test "removing the ordinary way does not touch just added" do
    delete list_item_path(list_items(:milk)), as: :turbo_stream

    assert_select "turbo-stream[action=remove][target$=_recent]", count: 0
    assert_select "form[action='#{restore_list_items_path}'] input[name=from]", count: 0
  end

  test "picking a category under just added keeps its removal" do
    post list_items_path, params: { list_item: { name: "Tahine" } }, as: :turbo_stream
    tahine = ListItem.find_by!(name: "Tahine")

    patch list_item_path(tahine), as: :turbo_stream, params: { from: "recent", recent_undo: "1",
      list_item: { name: "Tahine", category_id: categories(:dairy).id, lock_version: tahine.lock_version } }

    assert_select "turbo-stream[action=replace][target=#{ActionView::RecordIdentifier.dom_id(tahine, :recent)}] button[aria-label='Remover Tahine']"
  end

  test "create with several names lists only the added ones as just added" do
    post list_items_path, params: { list_item: { name: "Banana, Leite" } }, as: :turbo_stream

    assert_select "turbo-stream[target=recent_adds_list] li", count: 1
    assert_select "turbo-stream[target=recent_adds_list] li", text: /Banana/
  end

  test "what landed in Outros comes first under just added, within the limit of three" do
    post list_items_path, params: { list_item: { name: "Tahine, Banana, Maçã, Detergente, Arroz" } }, as: :turbo_stream

    names = css_select("turbo-stream[target=recent_adds_list] li > span.flex-1").map(&:text)
    assert_equal %w[Arroz Detergente Tahine], names

    post list_items_path, params: { list_item: { name: "Quinoa, Banana prata, Leite" } }, as: :turbo_stream
    assert_select "turbo-stream[target=recent_adds_list] li", count: 2
  end

  test "a duplicate leaves the just-added list alone" do
    post list_items_path, params: { list_item: { name: "Leite" } }, as: :turbo_stream

    assert_select "turbo-stream[target=recent_adds_list]", count: 0
  end

  test "picking a category under just added moves the item, learns it and refreshes that row" do
    post list_items_path, params: { list_item: { name: "Tahine" } }, as: :turbo_stream
    tahine = ListItem.find_by!(name: "Tahine")

    patch list_item_path(tahine), as: :turbo_stream, params: { from: "recent",
      list_item: { name: "Tahine", category_id: categories(:dairy).id, lock_version: tahine.lock_version } }

    assert_response :success
    assert_equal categories(:dairy), tahine.reload.category
    assert_equal categories(:dairy), ItemCategorizer.call("tahine")
    assert_select "turbo-stream[action=replace][target=list_items]"
    assert_select "turbo-stream[action=replace][target=#{ActionView::RecordIdentifier.dom_id(tahine, :recent)}] option[selected][value=?]", categories(:dairy).id.to_s
  end

  test "create with a pending duplicate keeps one item and points to it" do
    assert_no_difference "ListItem.count" do
      post list_items_path, params: { list_item: { name: "leite" } }, as: :turbo_stream
    end
    assert_response :success
    assert_select "turbo-stream[action=update][target=add_feedback] .text-warn", text: "Leite já está na lista"
    assert_includes response.body, %(target="#{ActionView::RecordIdentifier.dom_id(list_items(:milk))}")
    assert_includes response.body, "animate-highlight"
  end

  test "create with a purchased name revives that item instead of adding a row" do
    purchased = list_items(:detergent)

    assert_no_difference "ListItem.count" do
      post list_items_path, params: { list_item: { name: "detergente" } }, as: :turbo_stream
    end

    assert_response :success
    assert purchased.reload.pending?
    assert_nil purchased.purchased_at
    assert_equal "text/vnd.turbo-stream.html", response.media_type
    assert_select "turbo-stream[action=replace][target=list_item_form]"
    assert_select "turbo-stream[action=replace][target=#{ActionView::RecordIdentifier.dom_id(purchased)}]"
    assert_includes response.body, "animate-highlight"
  end

  test "create with a purchased name broadcasts the list" do
    assert_list_broadcast households(:home) do
      post list_items_path, params: { list_item: { name: "Detergente" } }, as: :turbo_stream
    end
  end

  test "create with several names adds them all and summarizes in the add feedback" do
    assert_difference "ListItem.count", 2 do
      post list_items_path, params: { list_item: { name: "Banana, Arroz" } }, as: :turbo_stream
    end

    assert_response :success
    assert_equal "text/vnd.turbo-stream.html", response.media_type
    assert_select "turbo-stream[action=replace][target=list_items]"
    assert_select "turbo-stream[action=update][target=add_feedback]", text: "2 itens adicionados · Arroz ficou em Outros"
    assert_select "turbo-stream[action=replace][target=list_item_form]" do
      assert_select "datalist#list_item_name_suggestions option[value=Banana]", count: 1
      assert_select "input#list_item_name[value]", count: 0
    end
    ListItem.where(name: %w[Banana Arroz]).each do |item|
      assert_select "turbo-stream[action=replace][target=#{ActionView::RecordIdentifier.dom_id(item)}] li.animate-highlight"
    end
  end

  test "create with several names mentions the ones already on the list and highlights them" do
    purchased = list_items(:detergent)

    assert_difference "ListItem.count", 1 do
      post list_items_path, params: { list_item: { name: "leite; detergente\nBanana" } }, as: :turbo_stream
    end

    assert purchased.reload.pending?
    assert_select "turbo-stream[target=add_feedback]", text: "2 itens adicionados · Detergente ficou em Outros · Leite já estava na lista"
    [ list_items(:milk), purchased, ListItem.find_by!(name: "Banana") ].each do |item|
      assert_select "turbo-stream[action=replace][target=#{ActionView::RecordIdentifier.dom_id(item)}] li.animate-highlight"
    end
  end

  test "create with several names counts revived items as added and says when nothing was added" do
    assert_no_difference "ListItem.count" do
      post list_items_path, params: { list_item: { name: "Leite, leite, Detergente" } }, as: :turbo_stream
    end

    assert_select "turbo-stream[target=add_feedback]", text: "1 item adicionado · Detergente ficou em Outros · Leite já estava na lista"

    assert_no_difference "ListItem.count" do
      post list_items_path, params: { list_item: { name: "Leite, Detergente" } }, as: :turbo_stream
    end

    assert_select "turbo-stream[target=add_feedback] .text-warn", text: "Nada adicionado · Leite e Detergente já estavam na lista"
  end

  test "create with several names broadcasts the list once" do
    assert_list_broadcast households(:home) do
      post list_items_path, params: { list_item: { name: "Arroz, Feijão, Banana, Leite" } }, as: :turbo_stream
    end
  end

  test "create with several names redirects for html" do
    post list_items_path, params: { list_item: { name: "Arroz, Feijão" } }

    assert_redirected_to root_path
    assert_equal 2, ListItem.where(name: %w[Arroz Feijão]).count
  end

  test "create with blank name re-renders the form" do
    assert_no_difference "ListItem.count" do
      post list_items_path, params: { list_item: { name: " " } }, as: :turbo_stream
    end
    assert_response :unprocessable_entity
  end

  test "toggle flips purchased state" do
    item = list_items(:milk)

    patch toggle_list_item_path(item), as: :turbo_stream
    assert item.reload.purchased?
    assert_not_nil item.purchased_at

    patch toggle_list_item_path(item), as: :turbo_stream
    assert item.reload.pending?
    assert_nil item.purchased_at
  end

  test "toggle conflicts when unticking would duplicate a pending name" do
    household = households(:home)
    purchased = household.list_items.create!(name: "Feijão", status: :purchased, purchased_at: Time.current)
    household.list_items.create!(name: "Feijao")

    patch toggle_list_item_path(purchased), as: :turbo_stream

    assert_response :conflict
    assert_includes response.body, "A lista mudou em outro aparelho"
    assert purchased.reload.purchased?
  end

  test "a frame request for a removed row answers not_found instead of resyncing" do
    item = list_items(:milk)

    get edit_list_item_path(item), headers: { "Turbo-Frame" => "row" }
    assert_response :success

    household = households(:home)
    other = Household.create!(name: "Outra").list_items.create!(name: "Arroz")

    get edit_list_item_path(other), headers: { "Turbo-Frame" => "row" }
    assert_response :not_found
    assert_not household.list_items.exists?(other.id)
  end

  test "shows the finish shopping button when something was purchased" do
    get root_path
    assert_select "form[action='#{shopping_trips_path}']:not([data-turbo-confirm])" do
      assert_select "button", text: "Compra feita"
    end
  end

  test "the finish hint says the bought items are kept in the history" do
    get root_path
    assert_select "#finish_shopping_hint",
      text: "Guarda 1 item no histórico para sugerir depois; pendentes continuam na lista."

    list_items(:milk).toggle_purchased!
    get root_path
    assert_select "#finish_shopping_hint",
      text: "Guarda 2 itens no histórico para sugerir depois; pendentes continuam na lista."
  end

  test "hides the finish shopping button when nothing was purchased" do
    list_items(:detergent).destroy!
    get root_path
    assert_select "form[action='#{shopping_trips_path}']", count: 0
  end

  test "the names past the 30th come back in the field, and the notice says so" do
    { 30 => [ nil, /\A\s*30 itens adicionados · 30 ficaram em Outros\s*\z/ ],
      31 => [ "item 31", /30 itens adicionados · 30 ficaram em Outros · 1 ficou no campo para adicionar em seguida/ ],
      35 => [ "item 31, item 32, item 33, item 34, item 35", /5 ficaram no campo/ ] }.each do |count, (value, notice)|
      ListItem.delete_all
      post list_items_path, params: { list_item: { name: (1..count).map { |n| "item #{n}" }.join(", ") } }, as: :turbo_stream

      assert_equal 30, ListItem.count
      field = css_select("turbo-stream[target=list_item_form] input[name='list_item[name]']").first
      value ? assert_equal(value, field["value"]) : assert_nil(field["value"])
      assert_select "turbo-stream[target=add_feedback]", text: notice
    end
  end
end
