#!/bin/sh
# Puts the buggy BankAccount.java back, so you can run the agent demo again.
cd "$(dirname "$0")"
rm -rf workspace && mkdir workspace
cp .original/BankAccount.java workspace/BankAccount.java
echo "Workspace reset: workspace/BankAccount.java has its 2 bugs again."
