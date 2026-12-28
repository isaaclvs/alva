# A lost phone: find it in the list and cut its access, leaving the others in.
# The PWA has no device list; there, changing the house password signs everyone out.
namespace :alva do
  desc "List the Android devices that still have access"
  task devices: :environment do
    devices = AndroidDevice.where(revoked_at: nil, access_digest: HouseholdAccess.token).order(:id)
    puts "Nenhum aparelho com acesso." if devices.empty?
    devices.each do |device|
      kind = device.sync? ? "app" : "widget"
      puts "#{device.id}\t#{device.name}\t#{kind}\tdesde #{device.created_at.to_date.strftime('%d/%m/%Y')}"
    end
  end

  desc "Revoke one Android device: bin/rails 'alva:revoke_device[12]'"
  task :revoke_device, [ :id ] => :environment do |_task, args|
    device = AndroidDevice.find_by(id: args[:id])
    abort "Aparelho não encontrado. Veja a lista com bin/rails alva:devices." unless device

    device.revoke!
    puts "#{device.name} (#{device.id}) não tem mais acesso."
  end
end
