#!/bin/sh
# Подключает GitVer указанной версии к сборке самого проекта
set -eu
cat > "$(dirname "$0")/../../.mvn/extensions.xml" <<XML
<extensions xmlns="http://maven.apache.org/EXTENSIONS/1.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
            xsi:schemaLocation="http://maven.apache.org/EXTENSIONS/1.0.0 http://maven.apache.org/xsd/core-extensions-1.0.0.xsd">
    <extension>
        <groupId>io.github.danilaslynko</groupId>
        <artifactId>gitver-extension-maven3</artifactId>
        <version>$1</version>
    </extension>
</extensions>
XML
