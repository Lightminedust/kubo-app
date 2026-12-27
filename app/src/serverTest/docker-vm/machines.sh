# The machines of the test: three that run, three off, one with a space in its name, and one whose name is the number
# of a machine that runs.
export LC_ALL=C
cd /var/lib/libvirt/images
until virsh -c qemu:///system list >/dev/null 2>&1; do sleep 0.5; done
virsh net-autostart default >/dev/null 2>&1
virsh net-start default >/dev/null 2>&1
make() {
    name="$1"; memory="$2"; cpus="$3"; stats="<stats period='5'/>"
    [ "$name" = ci-runner ] && stats=""
    virsh dominfo "$name" >/dev/null 2>&1 && return
    file="/var/lib/libvirt/images/$(echo "$name" | tr ' ' '-').qcow2"
    qemu-img create -q -f qcow2 -b cirros.img -F qcow2 "$file" "${4:-1G}"
    cat > /tmp/domain.xml <<XML
<domain type='qemu'>
  <name>$name</name>
  <memory unit='MiB'>$memory</memory>
  <vcpu>$cpus</vcpu>
  <os><type arch='x86_64'>hvm</type></os>
  <features><acpi/></features>
  <devices>
    <disk type='file' device='disk'><driver name='qemu' type='qcow2'/><source file='$file'/><target dev='vda' bus='virtio'/></disk>
    <interface type='network'><source network='default'/><model type='virtio'/></interface>
    <serial type='pty'/><memballoon model='virtio'>$stats</memballoon>
  </devices>
</domain>
XML
    virsh define /tmp/domain.xml >/dev/null
}
make database 512 2 8G
make web-front 256 1
make ci-runner 256 2
make "old shop" 192 1
make debian-13 1024 4 20G
make 3 128 1
virsh autostart database >/dev/null
for one in database web-front ci-runner; do virsh resume "$one" >/dev/null 2>&1; virsh start "$one" 2>&1 | grep -v "already active\|^$"; done
virsh list --all
