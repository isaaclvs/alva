class ListItemsController < ApplicationController
  def index
    @household = current_household
    @groups = @household.list_items_by_category
    @suggestions = BuyAgainSuggestions.call(@household)
    @habitual_item = HabitualItem.new

    respond_to do |format|
      format.html { @list_item = ListItem.new }
      # Resync when the app comes back to the foreground (list_refresh_controller.js).
      format.turbo_stream { render partial: "refresh", locals: { groups: @groups, suggestions: @suggestions, household: @household } }
    end
  end

  def create
    results = current_household.add_items(list_item_params[:name])
    return create_many(results) if results.many?

    result = results.first
    case result.outcome
    when :created, :revived
      @groups = current_household.list_items_by_category
      @suggestions = BuyAgainSuggestions.call(current_household)
      @revived_item = result.item if result.outcome == :revived
      @added_item = result.item
      @added_outcome = result.outcome
      @feedback = add_feedback_stream(helpers.add_item_notice(result), :added)
      respond_to do |format|
        format.turbo_stream
        format.html { redirect_to root_path }
      end
    when :duplicate
      existing = result.item
      render turbo_stream: [
        turbo_stream.replace("list_item_form", partial: "form", locals: { list_item: ListItem.new }),
        add_feedback_stream(helpers.add_item_notice(result), :already),
        turbo_stream.replace(existing, partial: "list_item", locals: { list_item: existing, highlight: true })
      ]
    else
      render turbo_stream: turbo_stream.replace("list_item_form", partial: "form", locals: { list_item: result.item }),
             status: :unprocessable_entity
    end
  end

  # The row again, for "Cancelar" in the edit form. Both only make sense inside
  # the row's frame; opened directly they go back to the list.
  def show
    @list_item = current_household.list_items.on_list.find_by(id: params[:id])
    return missing_or_stale_frame unless @list_item

    redirect_to root_path unless turbo_frame_request?
  end

  # Fix a typo or a wrong category, in place of the row.
  def edit
    @list_item = current_household.list_items.on_list.find_by(id: params[:id])
    return missing_or_stale_frame unless @list_item

    redirect_to root_path unless turbo_frame_request?
  end

  def update
    correction = params.expect(list_item: [ :name, :category_id, :lock_version ])
    current_household.with_list_lock do
      @list_item = current_household.list_items.on_list.find_by(id: params[:id])
      return missing_or_stale_item unless @list_item
      return stale_list_action if stale_version?(@list_item, correction[:lock_version])

      unless @list_item.correct(name: correction[:name], category_id: correction[:category_id])
        return render :edit, status: :unprocessable_entity
      end
    end

    # From "Acabou de adicionar": that row shows the new category too, and keeps
    # its "Remover" (only rows this add created have one).
    recent = turbo_stream.replace(helpers.dom_id(@list_item, :recent), partial: "recent_item",
      locals: { item: @list_item, undoable: params[:recent_undo].present? }) if params[:from] == "recent"
    render_list(extra: recent)
  rescue ListItem::StaleAction
    stale_list_action
  end

  def toggle
    current_household.with_list_lock do
      @list_item = current_household.list_items.on_list.find_by(id: params[:id])
      return missing_or_stale_item unless @list_item
      return stale_list_action if stale_version?(@list_item, params[:lock_version])

      previous_status = @list_item.status
      previous_purchased_at = @list_item.purchased_at
      return stale_list_action unless @list_item.toggle_purchased!

      @purchase_undo = PurchaseUndo.dump(@list_item, status: previous_status, purchased_at: previous_purchased_at)
    end

    message = @list_item.purchased? ? "#{@list_item.name} marcado" : "#{@list_item.name} desmarcado"
    render_list(category: @list_item.category, toast: { message: message, focus: row_toggle_selector(@list_item),
      undo: { path: undo_purchase_list_item_path(@list_item), params: { token: @purchase_undo } } })
  rescue ListItem::StaleAction
    stale_list_action
  end

  def undo_purchase
    snapshot = PurchaseUndo.load(params[:token])
    return head :not_found unless snapshot && snapshot["household_id"] == current_household.id && snapshot["id"].to_s == params[:id]

    current_household.with_list_lock do
      @list_item = current_household.list_items.on_list.find_by(id: snapshot["id"])
      return stale_list_action unless @list_item
      return stale_list_action unless @list_item.undo_purchase!(snapshot)
    end

    render_list(category: @list_item.category, toast: :clear)
  rescue ListItem::StaleAction
    stale_list_action
  end

  # For items added by mistake: no confirmation. The toast in the response
  # (only for whoever removed it) carries a signed snapshot to undo with. Also
  # reachable from "Acabou de adicionar" (`from=recent`), which then drops the
  # row and, on undo, puts it back.
  def destroy
    current_household.with_list_lock do
      @list_item = current_household.list_items.on_list.find_by(id: params[:id])
      item = @list_item
      return missing_or_stale_item unless item
      return stale_list_action if stale_version?(item, params[:lock_version])

      current_household.remove_item(item)
    end

    from_recent = params[:from] == "recent"
    undo = { path: restore_list_items_path, params: { token: ListItemSnapshot.dump(@list_item) } }
    undo[:params][:from] = "recent" if from_recent
    render_list extra: (turbo_stream.remove(helpers.dom_id(@list_item, :recent)) if from_recent),
      toast: { message: "#{@list_item.name} removido", undo: undo,
        focus: from_recent ? "#list_item_name" : row_toggle_selector(@list_item) }
  end

  # "Desfazer" on the toast. The token must be a valid, unexpired snapshot of
  # this household's item; if the item is already back (or its name was added
  # again meanwhile) there is nothing to restore and the list is just resynced.
  # Undone from "Acabou de adicionar" (`from=recent`), the row comes back too.
  def restore
    snapshot = ListItemSnapshot.load(params[:token])
    return head :not_found unless snapshot && snapshot["household_id"] == current_household.id

    restored = current_household.restore_item(snapshot)
    recent = if restored && params[:from] == "recent"
      turbo_stream.prepend "recent_adds_list", partial: "recent_item", locals: { item: restored, undoable: true }
    end

    render_list extra: recent, toast: :clear
  end

  private

  # Several names typed at once: the whole list, a summary in the form and a
  # highlight on every row that was added, revived or already there.
  def create_many(results)
    @groups = current_household.list_items_by_category
    @suggestions = BuyAgainSuggestions.call(current_household)
    @results = results.reject { |result| result.outcome == :invalid }
    added = @results.any? { |result| result.outcome.in?(%i[created revived]) }
    @rest = ItemNameSplitter.rest(list_item_params[:name])
    @feedback = add_feedback_stream(helpers.add_items_notice(@results, rest: @rest, point_out_fallback: true), added ? :added : :already)

    respond_to do |format|
      format.turbo_stream { render :create_many }
      format.html { redirect_to root_path }
    end
  end

  # Purchases refresh one category and shared counts; structural changes use
  # the whole list. `toast` (locals for _toast, or :clear) also
  # fills or empties the toast, but only in this response: it is not broadcast.
  def render_list(toast: nil, category: :all, extra: nil)
    respond_to do |format|
      format.turbo_stream do
        streams = [ list_refresh_stream(category: category) ]
        streams << toast_stream(toast) if toast
        streams << extra if extra
        render turbo_stream: streams
      end
      format.html { redirect_to root_path }
    end
  end

  # What an add did, for the add screen's live region. Only in this device's
  # response: the other device is not told what someone else typed.
  def add_feedback_stream(message, tone)
    turbo_stream.update "add_feedback", partial: "list_items/add_feedback", locals: { message: message, tone: tone }
  end

  # Where the keyboard lands when "Desfazer" takes the toast away: the row the
  # undo brings back (removing keeps the id, see Household#restore_item).
  def row_toggle_selector(item)
    "##{helpers.dom_id(item)} button[aria-pressed]"
  end

  def toast_stream(toast)
    return turbo_stream.update("toast", "") if toast == :clear

    turbo_stream.update "toast", partial: "list_items/toast", locals: toast
  end

  def list_item_params
    params.expect(list_item: [ :name ])
  end

  def missing_or_stale_item
    return head :not_found if ListItem.where(id: params[:id]).exists? && !current_household.list_items.where(id: params[:id]).exists?
    return stale_list_action unless params[:from] == "recent"

    # "Acabou de adicionar" outlived its item. It may well have been this
    # device that finished the purchase, so nobody else is blamed.
    stale_list_action notice: "Este item não está mais na lista.",
      extra: turbo_stream.remove("recent_list_item_#{params[:id].to_i}")
  end

  def missing_or_stale_frame
    return head :not_found if ListItem.where(id: params[:id]).exists? && !current_household.list_items.where(id: params[:id]).exists?

    return stale_list_action unless turbo_frame_request?

    render partial: "list_items/stale_frame", locals: { frame_id: request.headers["Turbo-Frame"] },
      status: :conflict
  end

  def stale_version?(item, version)
    version.present? && item.lock_version.to_s != version.to_s
  end
end
