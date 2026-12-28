/*
The MIT License

Copyright (c) 2016-2027 kong <congcoi123@gmail.com>

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in
all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
THE SOFTWARE.
*/

package com.tenio.core.fixture.transportlauncher;

import com.tenio.common.data.DataCollection;
import com.tenio.common.data.zero.ZeroMap;
import com.tenio.core.bootstrap.annotation.ClientCommand;
import com.tenio.core.command.client.AbstractClientCommandHandler;
import com.tenio.core.command.client.ExecutionMode;
import com.tenio.core.entity.Player;

/** Executes the same controlled serial input workload through the annotated command route. */
@ClientCommand(value = ConfiguredTransportOrderedCommand.COMMAND_CODE, profile = "command-fixture", execution = ExecutionMode.PLAYER)
public final class ConfiguredTransportOrderedCommand
    extends AbstractClientCommandHandler<Player, DataCollection> {

    /**
     * Command code reserved by the packaged ordered-command fixture.
     */
    static final short COMMAND_CODE = 61;


    /**
     * Creates the configured transport ordered command fixture.
     */
    public ConfiguredTransportOrderedCommand() {
    }

  @Override
  public void execute(Player player, DataCollection message) {
    ConfiguredTransportEcho.serialGameplay(player, ((ZeroMap) message).getString("proof"), "command");
  }
}
