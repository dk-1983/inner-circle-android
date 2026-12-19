FROM eclipse-temurin:17-jre-jammy
RUN apt-get -o Acquire::Retries=3 update && apt-get download apksigner libapksig-java && \
    for pkg in *.deb; do dpkg-deb -x "$pkg" /; done && rm -f *.deb && \
    apksigner version && keytool -help
