package org.enoch.snark.action.processor;

import org.enoch.snark.action.command.SendMessageToPlayerCommand;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.instance.si.module.consumer.gi.MessageActions;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

@Component
@Scope("prototype")
public class SendMessageToPlayerProcessor {

    public ExecutionIssue execute(MessageActions actions, SendMessageToPlayerCommand command) {
        actions.send(command.herf, command.message);
        return ExecutionIssue.NO_ISSUE;
    }


    @Override
    public String toString() {
        return "write message to player";
    }
}
