#!/bin/bash
# macOS 双击入口：Finder 中双击本文件，会用“终端”执行 ./start.sh
# 也可以在终端中执行：./start.command [start|stop|restart|status|logs]

cd "$(dirname "$0")" || exit 1

./start.sh "$@"
code=$?

echo
read -n 1 -s -r -p "按任意键关闭窗口..."
echo
exit $code
