package org.enoch.snark.action.processor;

import java.util.List;
import java.util.Optional;

import lombok.RequiredArgsConstructor;
import org.enoch.snark.action.command.GalaxyAnalyzeCommand;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.MessageEntity;
import org.enoch.snark.db.entity.TargetEntity;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.db.repository.MessageRepository;
import org.enoch.snark.db.repository.PlayerRepository;
import org.enoch.snark.db.repository.TargetRepository;
import org.enoch.snark.instance.service.MessageService;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.si.module.consumer.gi.Wd;
import org.enoch.snark.instance.si.module.consumer.gi.MessageReader;
import org.enoch.snark.instance.si.module.consumer.gi.MessageLink;
import org.enoch.snark.instance.si.module.consumer.gi.SeleniumMessageReader;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.enoch.snark.instance.model.to.SystemView;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import static org.enoch.common.type.UrlComponent.OVERVIEW;

@RequiredArgsConstructor
@Component
@Scope("prototype")
public class ReadMessageProcessor {

    private final Core core;
    private final ColonyRepository colonyRepository;
    private final TargetRepository targetRepository;
    private final PlayerRepository playerRepository;
    private final MessageRepository messageRepository;

    public ExecutionIssue execute(Wd wd) {
        return execute(wd.url(), new SeleniumMessageReader(wd));
    }

    public ExecutionIssue execute(GIUrl url, MessageReader reader) {
        url.openMessages();
        List<String> spyReports = reader.links();
        storeSpyMessage(url, reader, spyReports);
        return ExecutionIssue.NO_ISSUE;
    }

    private void storeSpyMessage(GIUrl url, MessageReader reader, List<String> links) {
        for(String link : links) {
            storeSpyMessage(reader, link);
        }
        ColonyEntity colony = url.openComponent(OVERVIEW, null);
        colonyRepository.save(colony);
    }

    private void storeSpyMessage(MessageReader reader, String link) {
        Long messageId = MessageLink.messageId(link);

        if (messageRepository.findByMessageId(messageId).isPresent()) return;

        MessageReader.Report report = reader.read(link);
        MessageEntity messageEntity = MessageEntity.create(report.content());
        messageEntity.messageId = messageId;
        messageRepository.save(messageEntity);
        if(MessageEntity.SPY.equals(messageEntity.type)) {
            TargetEntity spyTarget = report.target();
            System.err.println("Processing "+spyTarget.toPlanet());
            System.err.println("Resources "+spyTarget.getResources());
            if(spyTarget.position == 16) return;
            Optional<TargetEntity> targetOptional = targetRepository.find(spyTarget.toPlanet());
            if(targetOptional.isEmpty()) {
                System.err.println("Spy report for "+spyTarget.toPlanet()+" have no association for TargetEntity");
                AfterCommit.run(() -> {
                    MessageService.getInstance().release(spyTarget.toPlanet());
                    core.push(new GalaxyAnalyzeCommand(new SystemView(spyTarget.galaxy, spyTarget.system)));
                });
                return;
            }
            TargetEntity targetEntity = targetOptional.get();
            if(spyTarget.metal == null) { // not enough spy probe
//                targetEntity.player.spyLevel*=2; // out of range bug
                playerRepository.save(targetEntity.player);
            } else {
                targetEntity.update(spyTarget);
                targetRepository.save(targetEntity);
            }
            AfterCommit.run(() -> MessageService.getInstance().release(spyTarget.toPlanet()));
        }
    }

    @Override
    public String toString() {
        return "load messages";
    }
}
