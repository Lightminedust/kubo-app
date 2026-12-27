package com.kubo.packages;

/** What {@code read.sh}, {@code uses.sh} and {@code look.sh} print on a small server of a shop. */
final class PackageAnswers {

    static final String SERVER = """
            @@now
            1798154068 +0100
            apt 3.2.1ubuntu0.1
            arch amd64
            kernel 7.0.0-44-generic
            up 7895
            born 1796706655
            systemd yes
            os Ubuntu 26.04.1 LTS
            @@support
            version,codename,series,created,release,eol,eol-server,eol-esm,eol-legacy
            26.04 LTS,Resolute Raccoon,resolute,2025-10-09,2026-04-23,2031-05-29,2031-05-29,2036-04-23,2041-04-30
            @@room
            /dev/sda1 3881164 506572 /
            /dev/sda1 3881164 506572 /usr
            /dev/sda13 1012140 60648 /boot
            /dev/sda1 3881164 506572 /var
            @@downloads
            227104 curl_8.18.0-1ubuntu2.9_amd64.deb
            14000 shop-kept_1%3a2.0-1_all.deb
            @@packages
            curl\tamd64\t8.18.0-1ubuntu2.8\t520\tweb\toptional\tno\tii \tcurl\t\tlibc6, libcurl4t64\t\t\tcommand line tool for transferring data
            libcurl4t64:amd64\tamd64\t8.18.0-1ubuntu2.8\t900\tlibs\toptional\tno\tii \tcurl\t\tlibc6, libssl3t64\tca-certificates\tlibcurl4\teasy-to-use client-side URL transfer library
            libssl3t64:amd64\tamd64\t3.5.5-1ubuntu1\t6000\tlibs\toptional\tno\tii \topenssl\t\tlibc6\t\tlibssl3\tSecure Sockets Layer toolkit
            libc6:amd64\tamd64\t2.43-2ubuntu1\t13160\tlibs\trequired\tno\tii \tglibc\t\tlibgcc-s1\t\t\tGNU C Library
            nginx\tamd64\t1.28.3-2ubuntu1.14\t1480\tweb\toptional\tno\tii \tnginx\t\tlibc6, libssl3t64, nginx-common, logrotate | cron\t\thttpd, httpd-cgi\tsmall, powerful, scalable web/proxy server
            nginx-common\tall\t1.28.3-2ubuntu1.14\t220\tweb\toptional\tno\tii \tnginx\tdebconf | debconf-2.0\t\t\t\tsmall web server, its settings
            linux-image-7.0.0-44-generic\tamd64\t7.0.0-44.44\t17000\tkernel\toptional\tno\tii \tlinux-signed\t\t\t\t\tSigned kernel image generic
            linux-image-virtual\tamd64\t7.0.0-44.44\t12\tkernel\toptional\tno\tii \tlinux-meta\t\tlinux-image-7.0.0-44-generic\t\t\tVirtual Linux kernel image
            shop-agent\tall\t0.9\t20\tmisc\toptional\tno\tii \tshop-agent\t\tpython3\t\t\tThe agent of the shop
            python3\tamd64\t3.14.1-0ubuntu1\t100\tpython\timportant\tno\tii \tpython3-defaults\t\tlibc6\t\t\tinteractive high-level object-oriented language
            memcached\tamd64\t1.6.38-1\t700\tweb\toptional\tno\trc \tmemcached\t\tlibc6\t\t\tHigh-performance in-memory object caching system
            shop-broken\tall\t1.0\t20\tmisc\toptional\tno\tiF \tshop-broken\t\t\t\t\tIt cannot be set up
            shop-kept\tall\t1:1.0-1\t20\tmisc\toptional\tno\thi \tshop-kept\t\t\t\t\tIt stays as it is
            cowsay\tall\t3.03+dfsg2-8\t90\tgames\toptional\tno\tii \tcowsay\t\tperl\t\t\tconfigurable talking cow
            libc6:i386\ti386\t2.43-2ubuntu1\t11000\tlibs\toptional\tno\tii \tglibc\t\t\t\t\tGNU C Library
            @@written
            1796000000 curl
            1796000000 libc6:amd64
            1797000000 nginx
            1797000000 nginx-common
            1797000001 shop-agent
            1796000000 linux-image-virtual
            1796000000 python3
            @@automatic
            libcurl4t64 amd64
            libssl3t64 amd64
            nginx-common amd64
            linux-image-7.0.0-44-generic amd64
            cowsay amd64
            libc6 i386
            @@apt
            P Reading package lists...
            L Listing...
            L curl/resolute-updates,resolute-security 8.18.0-1ubuntu2.9 amd64 [upgradable from: 8.18.0-1ubuntu2.8]
            L curl/now 8.18.0-1ubuntu2.8 amd64 [installed,upgradable to: 8.18.0-1ubuntu2.9]
            L curl/resolute 8.18.0-1ubuntu2 amd64
            L
            L libcurl4t64/resolute-updates,resolute-security 8.18.0-1ubuntu2.9 amd64 [upgradable from: 8.18.0-1ubuntu2.8]
            L libcurl4t64/now 8.18.0-1ubuntu2.8 amd64 [installed,automatic,upgradable to: 8.18.0-1ubuntu2.9]
            L
            L nginx-common/resolute-updates 1.30.0-1 all [upgradable from: 1.28.3-2ubuntu1.14]
            L nginx/resolute-updates 1.30.0-1 amd64 [upgradable from: 1.28.3-2ubuntu1.14]
            L linux-image-virtual/resolute-updates 7.0.0-56.56 amd64 [upgradable from: 7.0.0-44.44]
            L python3/resolute-updates 3.14.2-0ubuntu1 amd64 [upgradable from: 3.14.1-0ubuntu1]
            L shop-kept/stable 1:2.0-1 all [upgradable from: 1:1.0-1]
            L shop-agent/now 0.9 all [installed,local]
            L libc6/resolute,now 2.43-2ubuntu1 amd64 [installed]
            P The following packages were automatically installed and are no longer required:
            P   cowsay
            P Use 'sudo apt autoremove' to remove it.
            P The following upgrades have been deferred due to phasing:
            P   python3
            P The following NEW packages will be installed:
            P   linux-image-7.0.0-56-generic
            P The following packages have been kept back:
            P   shop-kept
            P The following packages will be upgraded:
            P   curl libcurl4t64 linux-image-virtual nginx nginx-common
            P 5 upgraded, 1 newly installed, 0 to remove and 2 not upgraded.
            P Need to get 380 MB/381 MB of archives.
            P After this operation, 222 MB of additional disk space will be used.
            P 'http://archive.example.com/ubuntu/pool/main/c/curl/libcurl4t64_8.18.0-1ubuntu2.9_amd64.deb' libcurl4t64_8.18.0-1ubuntu2.9_amd64.deb 341000 MD5Sum:00
            P 'http://archive.example.com/ubuntu/pool/main/n/nginx/nginx_1.30.0-1_amd64.deb' nginx_1.30.0-1_amd64.deb 521000 MD5Sum:00
            P 'http://archive.example.com/ubuntu/pool/main/n/nginx/nginx-common_1.30.0-1_all.deb' nginx-common_1.30.0-1_all.deb 31000 MD5Sum:00
            P 'http://archive.example.com/ubuntu/pool/main/l/linux-signed/linux-image-7.0.0-56-generic_7.0.0-56.56_amd64.deb' linux-image-7.0.0-56-generic_7.0.0-56.56_amd64.deb 17093668 MD5Sum:00
            P 'http://archive.example.com/ubuntu/pool/main/l/linux-meta/linux-image-virtual_7.0.0-56.56_amd64.deb' linux-image-virtual_7.0.0-56.56_amd64.deb 2382 MD5Sum:00
            @@units
            nginx-common nginx.service
            shop-agent shop-agent.service
            shop-agent shop-agent@.service
            @@active
            nginx.service
            shop-agent.service
            shop-agent@paris.service
            shop-api.service
            @@scripts
            nginx-common.postinst _dh_action=restart
            nginx-common.postinst deb-systemd-invoke $_dh_action 'nginx.service' >/dev/null || true
            shop-agent.prerm if [ "$1" = remove ]; then
            shop-agent.prerm deb-systemd-invoke stop 'shop-agent.service' >/dev/null || true
            @@containers
            2
            kept
            @@ports
            tcp LISTEN 0 511 0.0.0.0:443 0.0.0.0:* users:(("nginx",pid=900,fd=6)) ino:1 sk:1 cgroup:/system.slice/nginx.service <->
            tcp LISTEN 0 511 127.0.0.1:8090 0.0.0.0:* users:(("python3",pid=950,fd=6)) ino:2 sk:2 cgroup:/system.slice/shop-api.service <->
            @@groups
            @@restart
            asked
            linux-base
            dbus
            linux-base
            @@aside
            1797100000 /etc/shop-agent.conf.dpkg-dist
            @@busy
            root /usr/bin/python3 /usr/bin/unattended-upgrade
            @@index
            1798129985 /var/lib/apt/periodic/update-success-stamp
            1798130000 /var/lib/apt/lists/partial
            @@habits
            APT::Periodic::Update-Package-Lists "1";
            APT::Periodic::Unattended-Upgrade "1";
            Unattended-Upgrade::Allowed-Origins "";
            Unattended-Upgrade::Allowed-Origins:: "${distro_id}:${distro_codename}";
            Unattended-Upgrade::Allowed-Origins:: "${distro_id}:${distro_codename}-security";
            tool yes
            Id=apt-daily.timer
            ActiveState=active
            NextElapseUSecRealtime=Fri 2026-12-25 12:17:23 UTC
            LastTriggerUSec=Thu 2026-12-24 21:05:45 UTC

            Id=apt-daily-upgrade.timer
            ActiveState=active
            NextElapseUSecRealtime=Fri 2026-12-25 06:16:16 UTC
            LastTriggerUSec=Thu 2026-12-24 14:29:18 UTC
            @@sources
            @@file /etc/apt/sources.list.d/shop.list
            deb https://apt.shop.example.com stable main

            @@history

            Start-Date: 2026-11-29  16:28:59
            Commandline: apt-get install -qqy linux-image-virtual
            Install: linux-image-7.0.0-44-generic:amd64 (7.0.0-44.44, automatic), linux-image-virtual:amd64 (7.0.0-44.44)
            End-Date: 2026-11-29  16:29:01

            Start-Date: 2026-12-11  12:10:00
            Commandline: apt-get -y -o Dpkg::Options::=--force-confold install nginx
            Requested-By: nell (1000)
            Install: nginx:amd64 (1.28.3-2ubuntu1.14), nginx-common:amd64 (1.28.3-2ubuntu1.14, automatic)
            End-Date: 2026-12-11  12:10:09

            Start-Date: 2026-12-20  06:12:00
            Commandline: /usr/bin/unattended-upgrade
            Upgrade: libssl3t64:amd64 (3.5.4-1ubuntu1, 3.5.5-1ubuntu1)
            Error: Sub-process /usr/bin/dpkg returned an error code (1)
            End-Date: 2026-12-20  06:12:40

            Start-Date: 2026-12-21  10:00:00
            Commandline: apt remove memcached
            Requested-By: nell (1000)
            Remove: memcached:amd64 (1.6.38-1)
            @@end
            """;

    static final String USES = """
            @@uses
            f 1 /usr/lib/x86_64-linux-gnu/libssl.so.3
            f 2 /usr/lib/x86_64-linux-gnu/libc.so.6
            f 3 /usr/sbin/nginx
            f 4 /usr/lib/x86_64-linux-gnu/libold.so.1.2.3
            f 5 /opt/shop/unknown
            u nginx.service 1! 2 3
            u shop-api.service 1! 2 5 4!
            u init.scope 2
            u user:1000 1! 2
            u user:1001 2
            @@owners
            libssl3t64:amd64: /usr/lib/x86_64-linux-gnu/libssl.so.3
            libc6:amd64: /lib/x86_64-linux-gnu/libc.so.6
            diversion by dash from: /usr/sbin/nginx
            nginx: /usr/sbin/nginx
            @@renamed
            libcurl4t64:amd64 libold.so.1
            @@users
            1000 nell
            1001 alex
            @@end
            """;

    static final String LOOK = """
            @@policy
            nginx:
              Installed: 1.28.3-2ubuntu1.14
              Candidate: 1.28.3-2ubuntu1.16
              Version table:
                 1.28.3-2ubuntu1.16 500
                    500 http://archive.example.com/ubuntu resolute-updates/main amd64 Packages
                    500 http://security.example.com/ubuntu resolute-security/main amd64 Packages
             *** 1.28.3-2ubuntu1.14 100
                    100 /var/lib/dpkg/status
                 1.28.3-2ubuntu1 500 (phased 40%)
                    500 http://archive.example.com/ubuntu resolute/main amd64 Packages
            @@show
            Package: nginx
            Architecture: amd64
            Version: 1.28.3-2ubuntu1.16
            Installed-Size: 1480
            Homepage: https://nginx.org
            Depends: libc6 (>= 2.43), libssl3t64 (>= 3.5.0), nginx-common
            Size: 521000
            Description-en: small, powerful, scalable web/proxy server
             Nginx ("engine X") is a high-performance web and reverse proxy server.
             .
             It has a small footprint.
            Description-md5: 00
            @@files
            d /etc/nginx
            f /etc/nginx/nginx.conf
            f /etc/default/nginx
            f /etc/init.d/nginx
            f /etc/ufw/applications.d/nginx
            f /usr/sbin/nginx
            f /usr/lib/systemd/system/nginx.service
            @@end
            """;

    private PackageAnswers() {
    }
}
