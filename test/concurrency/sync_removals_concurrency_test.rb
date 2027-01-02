require "test_helper"
require "support/barrier"

class SyncRemovalsConcurrencyTest < ActiveSupport::TestCase
  self.use_transactional_tests = false

  setup do
    @old_digest = ENV["ALVA_PASSWORD_DIGEST"]
    ENV["ALVA_PASSWORD_DIGEST"] = BCrypt::Password.create("teste", cost: 4).to_s
    @home = Household.create!(name: "Remover #{SecureRandom.hex(4)}")
    @device, = AndroidDevice.issue(household: @home, name: "Ana", scope: AndroidDevice::SYNC)
    @item = @home.list_items.create!(name: "Tapioca")
  end

  teardown do
    ENV["ALVA_PASSWORD_DIGEST"] = @old_digest
    SyncCommand.where(household: @home).delete_all
    SyncAlias.where(household: @home).delete_all
    SyncTombstone.where(household: @home).delete_all
    ListItem.where(household: @home).delete_all
    AndroidDevice.where(household: @home).delete_all
    @home.delete
  end

  test "concurrent removals from one version have exactly one effect" do
    commands = 2.times.map { remove }
    results = race(commands)
    assert_equal %w[applied rejected], results.map { |result| result[:status] }.sort
    assert_equal "gone", results.find { |result| result[:status] == "rejected" }[:error]
    assert_equal 1, @home.reload.sync_revision
    assert_equal 1, SyncTombstone.where(household: @home).count
    assert_equal 1, SyncCommand.where(household: @home).count
  end

  private

  def remove
    { "id" => SecureRandom.uuid, "type" => "remove_item", "payload" => { "public_id" => @item.public_id },
      "preconditions" => { "lock_version" => @item.lock_version } }
  end

  def submit(command, device: @device) = SyncCommandProcessor.new(device: device).call([ command ]).first

  def race(commands)
    barrier = Barrier.new(commands.size)
    commands.map do |command|
      Thread.new do
        barrier.wait
        ActiveRecord::Base.connection_pool.with_connection do
          submit(command, device: AndroidDevice.find(@device.id))
        end
      end
    end.map(&:value)
  end
end
