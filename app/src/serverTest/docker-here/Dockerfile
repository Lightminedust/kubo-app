# A computer with Linux on it, for the Kubo that runs there: an account that has to type its password to do everything.
FROM eclipse-temurin:21-jdk
RUN apt-get update && apt-get install -y --no-install-recommends sudo procps iproute2 cron git && rm -rf /var/lib/apt/lists/*
RUN useradd -m -s /bin/bash -G sudo nell && echo nell:word-of-nell | chpasswd && useradd -m -s /bin/bash lea
USER nell
WORKDIR /home/nell
