require "test_helper"

class SyncHabitualsTest < ActionDispatch::IntegrationTest
  setup do
    @old_digest = ENV["ALVA_PASSWORD_DIGEST"]
    ENV["ALVA_PASSWORD_DIGEST"] = BCrypt::Password.create("teste", cost: 4).to_s
    @home = households(:home)
    _, @token = AndroidDevice.issue(household: @home, name: "Native", scope: AndroidDevice::SYNC)
    @headers = { "Authorization" => "Bearer #{@token}" }
  end
  teardown { ENV["ALVA_PASSWORD_DIGEST"] = @old_digest }

  test "habituals of the snapshot go on the list over the endpoint" do
    @home.add_habitual_item("Café")
    get "/api/v1/snapshot", headers: @headers
    habitual_id = response.parsed_body["habitual_items"].sole["public_id"]

    added = send_command(command("add_habituals", public_ids: [ habitual_id ]))

    assert_equal "applied", added["status"]
    get "/api/v1/snapshot", headers: @headers
    snapshot = response.parsed_body
    assert snapshot["list_items"].any? { |item| item["name"] == "Café" }
    assert_equal [ habitual_id ], snapshot["habitual_items"].map { |habitual| habitual["public_id"] }
  end

  test "an add_only credential cannot run the commands" do
    @home.add_habitual_item("Café")
    _, add_only = AndroidDevice.issue(household: @home, name: "Widget")

    post "/api/v1/commands", params: { commands: [ command("add_habituals", all: true) ] }, as: :json,
      headers: { "Authorization" => "Bearer #{add_only}" }

    assert_response :forbidden
    assert_nil @home.pending_item_named("Café")
  end

  private

  def command(type, **payload) = { id: SecureRandom.uuid, type:, payload: }

  def send_command(command)
    post "/api/v1/commands", params: { commands: [ command ] }, as: :json, headers: @headers
    assert_response :success
    response.parsed_body.fetch("results").first
  end
end
