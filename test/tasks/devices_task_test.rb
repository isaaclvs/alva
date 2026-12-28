require "test_helper"
require "rake"

class DevicesTaskTest < ActiveSupport::TestCase
  setup do
    @previous_digest = ENV["ALVA_PASSWORD_DIGEST"]
    ENV["ALVA_PASSWORD_DIGEST"] = BCrypt::Password.create("senha-de-teste", cost: 4).to_s
    Rails.application.load_tasks unless Rake::Task.task_defined?("alva:devices")
    @lost, @lost_secret = AndroidDevice.issue(household: households(:home), name: "Celular perdido", scope: "sync")
    @kept, @kept_secret = AndroidDevice.issue(household: households(:home), name: "Tablet", scope: "sync")
  end

  teardown { ENV["ALVA_PASSWORD_DIGEST"] = @previous_digest }

  test "revoking one device cuts only its access and takes it off the list" do
    assert_match(/#{@lost.id}\tCelular perdido\tapp/, run_task("alva:devices"))

    assert_match(/Celular perdido/, run_task("alva:revoke_device", @lost.id.to_s))

    assert_nil AndroidDevice.authenticate(@lost_secret)
    assert_equal @kept, AndroidDevice.authenticate(@kept_secret)
    listed = run_task("alva:devices")
    assert_no_match(/Celular perdido/, listed)
    assert_match(/Tablet/, listed)
  end

  test "an unknown id stops with an explanation" do
    _out, err = capture_io { assert_raises(SystemExit) { invoke("alva:revoke_device", "0") } }

    assert_match(/não encontrado/, err)
  end

  private

  def run_task(name, *args) = capture_io { invoke(name, *args) }.first

  def invoke(name, *args)
    Rake::Task[name].reenable
    Rake::Task[name].invoke(*args)
  end
end
