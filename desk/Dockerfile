# Build from the repository root with -f desk/Dockerfile.
FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /src
COPY android/app/src/main/java/ android/app/src/main/java/
COPY desk/ desk/
WORKDIR /src/desk
RUN ./gradlew --no-daemon --max-workers=2 -Pkotlin.compiler.execution.strategy=in-process test installDist

FROM eclipse-temurin:21-jdk-jammy AS cli
ARG TARGETARCH
WORKDIR /download
RUN set -eu; case "$TARGETARCH" in \
      amd64) arch=x86_64; host_sha=2de8c46ca180946201e04e0ccbdadc595c859b95a4530310ae07b9e6a9636c98; sha=5e71d014a798f154f0bf569f7b3b580b6506ddc3981fadbe8c7947c9bb8ea008 ;; \
      arm64) arch=aarch64; host_sha=e8bf862489d767f387807ddfd3b1c2c5fd51ecfba38d9fc432a35c83b92590e8; sha=4ed8e88d543f90fb5d695303f739f3ec50a515cf1d8cf04f6c24e3d5c9b7409c ;; \
      *) exit 1 ;; esac; \
    fetch() { \
      name="$1-$arch-unknown-linux-musl"; \
      curl -fsSL --retry 3 -o cli.tgz "https://github.com/openai/codex/releases/download/rust-v0.180.0/$name.tar.gz"; \
      echo "$2  cli.tgz" | sha256sum -c -; \
      tar -xzf cli.tgz "$name"; install -m 0755 "$name" "/usr/local/bin/$1"; \
    }; \
    fetch codex "$sha"; fetch codex-code-mode-host "$host_sha"

FROM eclipse-temurin:21-jre-jammy
ENV HOME=/home/desk XDG_DATA_HOME=/data XDG_CONFIG_HOME=/config CODEX_HOME=/codex \
    PARALLAX_CODEX_SERIAL=1 JAVA_OPTS="-Dorg.sqlite.tmpdir=/tmp -Djava.io.tmpdir=/tmp"
RUN useradd -m -u 10001 desk && install -d -m 0700 -o desk -g desk /data /codex /config/parallax
COPY --from=build /src/desk/build/install/parallax-desk/ /opt/desk/
COPY --from=cli /usr/local/bin/codex /usr/local/bin/codex-code-mode-host /usr/local/bin/
WORKDIR /home/desk
USER 10001:10001
RUN codex --version | grep -F '0.180.0' && codex-code-mode-host --help >/dev/null
ENTRYPOINT ["/opt/desk/bin/parallax-desk"]
CMD ["phase0", "check"]
