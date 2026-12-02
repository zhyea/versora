package com.versora.chat;

import com.versora.chat.dto.ChatAskDto;
import com.versora.chat.dto.ChatHistoryDto;
import com.versora.common.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/chat")
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @PostMapping(value = "/stream", produces = "text/event-stream;charset=UTF-8")
    public SseEmitter stream(@Valid @RequestBody ChatAskDto dto) {
        return chatService.streamAsk(dto);
    }

    @GetMapping("/history")
    public ApiResponse<ChatHistoryDto> history(@RequestParam Long chapterId) {
        return ApiResponse.ok(chatService.history(chapterId));
    }
}
