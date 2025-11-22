/*
 * Copyright 2018 John Grosh <john.a.grosh@gmail.com>.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.jagrosh.jmusicbot.commands.music;

import com.jagrosh.jdautilities.command.CommandEvent;
import com.jagrosh.jmusicbot.Bot;
import com.jagrosh.jmusicbot.audio.AudioHandler;
import com.jagrosh.jmusicbot.audio.QueuedTrack;
import com.jagrosh.jmusicbot.audio.RequestMetadata;
import com.jagrosh.jmusicbot.commands.MusicCommand;
import com.jagrosh.jmusicbot.playlist.PlaylistLoader.Playlist;
import com.jagrosh.jmusicbot.utils.FormatUtil;
import com.sedmelluq.discord.lavaplayer.player.AudioLoadResultHandler;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.track.AudioPlaylist;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import net.dv8tion.jda.api.interactions.components.ActionRow;
import net.dv8tion.jda.api.interactions.components.buttons.Button;
import net.dv8tion.jda.api.interactions.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.interactions.components.selections.StringSelectMenu;
import net.dv8tion.jda.api.interactions.components.text.TextInput;
import net.dv8tion.jda.api.interactions.components.text.TextInputStyle;
import net.dv8tion.jda.api.interactions.modals.Modal;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.StringSelectInteractionEvent;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Control command that displays playlist buttons and control buttons
 * Ported from control.js functionality
 *
 * @author John Grosh <john.a.grosh@gmail.com>
 */
public class ControlCmd extends MusicCommand 
{
    public ControlCmd(Bot bot)
    {
        super(bot);
        this.name = "control";
        this.help = "displays playlist and playback control buttons";
        this.aliases = bot.getConfig().getAliases(this.name);
        this.beListening = true;
        this.bePlaying = false;
        this.guildOnly = true;
    }

    @Override
    public void doCommand(CommandEvent event) 
    {
        // Get available playlists
        List<String> playlistNames = bot.getPlaylistLoader().getPlaylistNames();
        
        if(playlistNames == null || playlistNames.isEmpty())
        {
            event.reply(event.getClient().getWarning() + " No playlists available!");
            return;
        }

        // Create button rows for playlists (max 5 buttons per row)
        List<ActionRow> playlistRows = new ArrayList<>();
        List<Button> currentRowButtons = new ArrayList<>();
        
        for(int i = 0; i < playlistNames.size(); i++)
        {
            String playlistName = playlistNames.get(i);
            Button button = Button.primary("playlist_" + playlistName, playlistName);
            currentRowButtons.add(button);
            
            // Add row when we have 5 buttons or reached the end
            if(currentRowButtons.size() == 5 || i == playlistNames.size() - 1)
            {
                playlistRows.add(ActionRow.of(currentRowButtons));
                currentRowButtons = new ArrayList<>();
                
                // Discord limit: max 5 action rows per message (25 buttons)
                // Send message and start a new batch
                if(playlistRows.size() == 5)
                {
                    event.getChannel().sendMessage("**Select a playlist:**")
                        .setComponents(playlistRows)
                        .queue();
                    playlistRows = new ArrayList<>();
                }
            }
        }

        // Send remaining playlist buttons if any
        if(!playlistRows.isEmpty())
        {
            event.getChannel().sendMessage("**Select a playlist:**")
                .setComponents(playlistRows)
                .queue();
        }

        // Create control buttons row
        List<Button> controlButtons = new ArrayList<>();
        controlButtons.add(Button.primary("control_loop", "🔁 Loop"));
        controlButtons.add(Button.secondary("control_shuffle", "Shuffle"));
        controlButtons.add(Button.secondary("control_skip", "Skip"));
        controlButtons.add(Button.secondary("control_pause", "Pause"));
        controlButtons.add(Button.success("control_resume", "Resume"));
        
        // Send control buttons
        event.getChannel().sendMessage("**Playback Controls:**")
            .setComponents(ActionRow.of(controlButtons))
            .queue();
            
        // Send YouTube button in a separate row
        Button youtubeButton = Button.danger("control_youtube", "▶️ Play from YouTube");
        event.getChannel().sendMessage("**Quick Play:**")
            .setComponents(ActionRow.of(youtubeButton))
            .queue();

        // Register button interaction listener
        event.getJDA().addEventListener(new ControlButtonListener(event, bot));
        
        event.reply(event.getClient().getSuccess() + " Control panel activated!");
    }

    /**
     * Listener for button interactions
     */
    private static class ControlButtonListener extends ListenerAdapter
    {
        private final CommandEvent originalEvent;
        private final Bot bot;
        private int interactionCount = 0;
        private String currentPlaylistName = null;
        private final List<AudioTrack> loadedPlaylistTracks = new ArrayList<>();

        public ControlButtonListener(CommandEvent originalEvent, Bot bot)
        {
            this.originalEvent = originalEvent;
            this.bot = bot;
        }
        
        private void resendPlaylistButtons()
        {
            List<String> playlistNames = bot.getPlaylistLoader().getPlaylistNames();
            if(playlistNames == null || playlistNames.isEmpty())
                return;
                
            List<ActionRow> playlistRows = new ArrayList<>();
            List<Button> currentRowButtons = new ArrayList<>();
            
            for(int i = 0; i < playlistNames.size(); i++)
            {
                String playlistName = playlistNames.get(i);
                Button button = Button.primary("playlist_" + playlistName, playlistName);
                currentRowButtons.add(button);
                
                if(currentRowButtons.size() == 5 || i == playlistNames.size() - 1)
                {
                    playlistRows.add(ActionRow.of(currentRowButtons));
                    currentRowButtons = new ArrayList<>();
                    
                    if(playlistRows.size() == 5)
                    {
                        originalEvent.getChannel().sendMessage("**Select a playlist:**")
                            .setComponents(playlistRows)
                            .queue();
                        playlistRows = new ArrayList<>();
                    }
                }
            }
            
            if(!playlistRows.isEmpty())
            {
                originalEvent.getChannel().sendMessage("**Select a playlist:**")
                    .setComponents(playlistRows)
                    .queue();
            }
            
            // Resend control buttons
            List<Button> controlButtons = new ArrayList<>();
            controlButtons.add(Button.primary("control_loop", "🔁 Loop"));
            controlButtons.add(Button.secondary("control_shuffle", "Shuffle"));
            controlButtons.add(Button.secondary("control_skip", "Skip"));
            controlButtons.add(Button.secondary("control_pause", "Pause"));
            controlButtons.add(Button.success("control_resume", "Resume"));
            
            originalEvent.getChannel().sendMessage("**Playback Controls:**")
                .setComponents(ActionRow.of(controlButtons))
                .queue();
                
            // Resend YouTube button
            Button youtubeButton = Button.danger("control_youtube", "▶️ Play from YouTube");
            originalEvent.getChannel().sendMessage("**Quick Play:**")
                .setComponents(ActionRow.of(youtubeButton))
                .queue();
        }
        
        private void sendSongBrowser()
        {
            if(currentPlaylistName == null || loadedPlaylistTracks.isEmpty())
                return;
                
            int songsPerPage = 25;
            int totalPages = (int) Math.ceil((double) loadedPlaylistTracks.size() / songsPerPage);
            
            // Send first page
            sendSongBrowserPage(0, totalPages);
        }
        
        private void sendSongBrowserPage(int page, int totalPages)
        {
            int songsPerPage = 25;
            int startIndex = page * songsPerPage;
            int endIndex = Math.min(startIndex + songsPerPage, loadedPlaylistTracks.size());
            
            // Build select menu with tracks for this page
            StringSelectMenu.Builder menuBuilder = StringSelectMenu.create("song_select")
                .setPlaceholder("Choose a song from " + currentPlaylistName);
            
            for(int i = startIndex; i < endIndex; i++)
            {
                AudioTrack track = loadedPlaylistTracks.get(i);
                String title = track.getInfo().title;
                if(title.length() > 100)
                    title = title.substring(0, 97) + "...";
                menuBuilder.addOption(title, "song_" + i, "#" + (i + 1) + " | " + track.getInfo().author);
            }
            
            List<ActionRow> components = new ArrayList<>();
            components.add(ActionRow.of(menuBuilder.build()));
            
            // Add navigation buttons if there are multiple pages
            if(totalPages > 1)
            {
                List<Button> navButtons = new ArrayList<>();
                
                if(page > 0)
                {
                    navButtons.add(Button.secondary("browse_page_" + (page - 1), "◀ Previous"));
                }
                
                navButtons.add(Button.secondary("browse_page_disabled", "Page " + (page + 1) + "/" + totalPages).asDisabled());
                
                if(page < totalPages - 1)
                {
                    navButtons.add(Button.secondary("browse_page_" + (page + 1), "Next ▶"));
                }
                
                components.add(ActionRow.of(navButtons));
            }
            
            String message = "**Select a song from " + currentPlaylistName + ":** (" + loadedPlaylistTracks.size() + " total)";
            if(totalPages > 1)
            {
                message += "\nShowing songs " + (startIndex + 1) + "-" + endIndex;
            }
            
            originalEvent.getChannel().sendMessage(message)
                .setComponents(components)
                .queue();
        }
        
        private void showSongBrowserPage(ButtonInteractionEvent event, int page)
        {
            int songsPerPage = 25;
            int totalPages = (int) Math.ceil((double) loadedPlaylistTracks.size() / songsPerPage);
            int startIndex = page * songsPerPage;
            int endIndex = Math.min(startIndex + songsPerPage, loadedPlaylistTracks.size());
            
            // Build select menu with tracks for this page
            StringSelectMenu.Builder menuBuilder = StringSelectMenu.create("song_select")
                .setPlaceholder("Choose a song from " + currentPlaylistName);
            
            for(int i = startIndex; i < endIndex; i++)
            {
                AudioTrack track = loadedPlaylistTracks.get(i);
                String title = track.getInfo().title;
                if(title.length() > 100)
                    title = title.substring(0, 97) + "...";
                menuBuilder.addOption(title, "song_" + i, "#" + (i + 1) + " | " + track.getInfo().author);
            }
            
            List<ActionRow> components = new ArrayList<>();
            components.add(ActionRow.of(menuBuilder.build()));
            
            // Add navigation buttons if there are multiple pages
            if(totalPages > 1)
            {
                List<Button> navButtons = new ArrayList<>();
                
                if(page > 0)
                {
                    navButtons.add(Button.secondary("browse_page_" + (page - 1), "◀ Previous"));
                }
                
                navButtons.add(Button.secondary("browse_page_disabled", "Page " + (page + 1) + "/" + totalPages).asDisabled());
                
                if(page < totalPages - 1)
                {
                    navButtons.add(Button.secondary("browse_page_" + (page + 1), "Next ▶"));
                }
                
                components.add(ActionRow.of(navButtons));
            }
            
            String message = "**Select a song from " + currentPlaylistName + ":** (" + loadedPlaylistTracks.size() + " total)";
            if(totalPages > 1)
            {
                message += "\nShowing songs " + (startIndex + 1) + "-" + endIndex;
            }
            
            event.reply(message)
                .addComponents(components)
                .setEphemeral(true)
                .queue();
        }

        @Override
        public void onButtonInteraction(ButtonInteractionEvent event)
        {
            // Only handle events from the same guild
            if(event.getGuild() == null || !event.getGuild().equals(originalEvent.getGuild()))
                return;

            String componentId = event.getComponentId();
            AudioHandler handler = (AudioHandler)event.getGuild().getAudioManager().getSendingHandler();
            
            // Handle browse page navigation
            if(componentId.startsWith("browse_page_") && !componentId.equals("browse_page_disabled"))
            {
                int page = Integer.parseInt(componentId.substring(12));
                int songsPerPage = 25;
                int totalPages = (int) Math.ceil((double) loadedPlaylistTracks.size() / songsPerPage);
                showSongBrowserPage(event, page);
                return;
            }
            
            // Increment interaction counter and resend playlist buttons every 3 interactions
            interactionCount++;
            if(interactionCount % 3 == 0)
            {
                resendPlaylistButtons();
                sendSongBrowser();
            }

            // Handle playlist buttons
            if(componentId.startsWith("playlist_"))
            {
                String playlistName = componentId.substring(9); // Remove "playlist_" prefix
                
                Playlist playlist = bot.getPlaylistLoader().getPlaylist(playlistName);
                if(playlist == null)
                {
                    event.reply("❌ | Could not find playlist `" + playlistName + "`").setEphemeral(true).queue();
                    return;
                }

                // Acknowledge the interaction first
                event.deferReply().queue(hook -> {
                    // Store the current playlist name and clear previous tracks
                    currentPlaylistName = playlistName;
                    loadedPlaylistTracks.clear();
                    
                    // Ensure bot is connected to voice channel
                    if(event.getMember().getVoiceState() == null || event.getMember().getVoiceState().getChannel() == null)
                    {
                        hook.editOriginal("❌ | You need to be in a voice channel!").queue();
                        return;
                    }
                    
                    // Connect to voice channel if not connected
                    try
                    {
                        event.getGuild().getAudioManager().openAudioConnection(event.getMember().getVoiceState().getChannel());
                    }
                    catch(Exception e)
                    {
                        // Already connected or failed to connect, continue anyway
                    }
                    
                    // Load playlist tracks
                    final int[] loadedCount = {0};
                    final boolean[] shouldSkip = {false};
                    
                    // Clear queue and prepare to load new playlist
                    if(handler != null)
                    {
                        handler.getQueue().clear();
                        // If something is playing, we'll skip to the new playlist after loading
                        shouldSkip[0] = handler.getPlayer().getPlayingTrack() != null;
                    }
                    
                    playlist.loadTracks(bot.getPlayerManager(), 
                        (track) -> {
                            if(handler != null)
                            {
                                // Keep track of loaded tracks for browsing
                                loadedPlaylistTracks.add(track);
                                handler.addTrack(new QueuedTrack(track, new RequestMetadata(event.getUser(), new RequestMetadata.RequestInfo(playlistName, track.getInfo().uri))));
                                loadedCount[0]++;
                            }
                        }, 
                        () -> {
                            String message = loadedCount[0] > 0 
                                ? "✅ | Loaded **" + loadedCount[0] + "** tracks from **" + playlistName + "**!"
                                : "⚠️ | No tracks were loaded from the playlist.";
                            
                            hook.editOriginal(message).queue();
                            
                            // Shuffle and start playing the new playlist
                            if(handler != null && loadedCount[0] > 0)
                            {
                                handler.getQueue().shuffle(event.getUser().getIdLong());
                                // Skip current track to start the new playlist
                                if(shouldSkip[0])
                                {
                                    handler.getPlayer().stopTrack();
                                }
                            }
                            
                            // Send song browser after playlist loads
                            sendSongBrowser();
                        });
                });
            }
            // Handle control buttons
            else if(componentId.startsWith("control_"))
            {
                String action = componentId.substring(8); // Remove "control_" prefix
                
                // Handle YouTube button - show modal for link input
                if(action.equals("youtube"))
                {
                    TextInput urlInput = TextInput.create("youtube_url", "YouTube URL or Search Query", TextInputStyle.SHORT)
                        .setPlaceholder("Enter YouTube URL or search terms")
                        .setRequired(true)
                        .build();
                        
                    Modal modal = Modal.create("youtube_modal", "Play from YouTube")
                        .addComponents(ActionRow.of(urlInput))
                        .build();
                        
                    event.replyModal(modal).queue();
                    return;
                }
                
                switch(action)
                {
                    case "loop":
                        if(handler == null || handler.getPlayer().getPlayingTrack() == null)
                        {
                            event.reply("❌ | No music is being played!").setEphemeral(true).queue();
                            return;
                        }
                        AudioTrack currentTrack = handler.getPlayer().getPlayingTrack();
                        boolean isLooping = currentTrack.getUserData() instanceof Boolean && (Boolean) currentTrack.getUserData();
                        
                        if(isLooping)
                        {
                            currentTrack.setUserData(false);
                            event.reply("🔁 | Loop disabled for **" + currentTrack.getInfo().title + "**!").queue();
                        }
                        else
                        {
                            currentTrack.setUserData(true);
                            event.reply("🔁 | Now looping **" + currentTrack.getInfo().title + "**!").queue();
                        }
                        break;
                        
                    case "shuffle":
                        if(handler == null || handler.getPlayer().getPlayingTrack() == null)
                        {
                            event.reply("❌ | No music is being played!").setEphemeral(true).queue();
                            return;
                        }
                        handler.getQueue().shuffle(event.getUser().getIdLong());
                        event.reply("🔀 | Shuffled the queue!").queue();
                        break;
                        
                    case "skip":
                        if(handler == null || handler.getPlayer().getPlayingTrack() == null)
                        {
                            event.reply("❌ | No music is being played!").setEphemeral(true).queue();
                            return;
                        }
                        String trackTitle = handler.getPlayer().getPlayingTrack().getInfo().title;
                        handler.getPlayer().stopTrack();
                        event.reply("⏭ | Skipped **" + trackTitle + "**!").queue();
                        break;
                        
                    case "pause":
                        if(handler == null || handler.getPlayer().getPlayingTrack() == null)
                        {
                            event.reply("❌ | No music is being played!").setEphemeral(true).queue();
                            return;
                        }
                        if(handler.getPlayer().isPaused())
                        {
                            event.reply("⚠️ | The player is already paused!").setEphemeral(true).queue();
                            return;
                        }
                        handler.getPlayer().setPaused(true);
                        event.reply("⏸ | Paused the player!").queue();
                        break;
                        
                    case "resume":
                        if(handler == null || handler.getPlayer().getPlayingTrack() == null)
                        {
                            event.reply("❌ | No music is being played!").setEphemeral(true).queue();
                            return;
                        }
                        if(!handler.getPlayer().isPaused())
                        {
                            event.reply("⚠️ | The player is not paused!").setEphemeral(true).queue();
                            return;
                        }
                        handler.getPlayer().setPaused(false);
                        event.reply("▶ | Resumed the player!").queue();
                        break;
                        
                    default:
                        event.reply("❌ | Unknown control action!").setEphemeral(true).queue();
                }
            }
        }
        
        @Override
        public void onStringSelectInteraction(StringSelectInteractionEvent event)
        {
            // Only handle events from the same guild
            if(event.getGuild() == null || !event.getGuild().equals(originalEvent.getGuild()))
                return;
                
            String componentId = event.getComponentId();
            
            if(componentId.equals("song_select"))
            {
                AudioHandler handler = (AudioHandler)event.getGuild().getAudioManager().getSendingHandler();
                
                if(handler == null || loadedPlaylistTracks.isEmpty())
                {
                    event.reply("❌ | No playlist loaded!").setEphemeral(true).queue();
                    return;
                }
                
                String selectedValue = event.getValues().get(0);
                int songIndex = Integer.parseInt(selectedValue.substring(5)); // Remove "song_" prefix
                
                if(songIndex >= loadedPlaylistTracks.size())
                {
                    event.reply("❌ | Invalid song selection!").setEphemeral(true).queue();
                    return;
                }
                
                // Clear queue and load from selected song onwards
                handler.getQueue().clear();
                
                // Add tracks from selected position to end
                for(int i = songIndex; i < loadedPlaylistTracks.size(); i++)
                {
                    AudioTrack track = loadedPlaylistTracks.get(i).makeClone();
                    handler.addTrack(new QueuedTrack(track, new RequestMetadata(event.getUser(), new RequestMetadata.RequestInfo(currentPlaylistName, track.getInfo().uri))));
                }
                
                // Skip to start playing the selected song
                if(handler.getPlayer().getPlayingTrack() != null)
                {
                    handler.getPlayer().stopTrack();
                }
                
                AudioTrack selectedTrack = loadedPlaylistTracks.get(songIndex);
                event.reply("⏭ | Now playing: **" + selectedTrack.getInfo().title + "** (#" + (songIndex + 1) + " from **" + currentPlaylistName + "**)").setEphemeral(true).queue();
                
                // Increment interaction counter and check for resend
                interactionCount++;
                if(interactionCount % 3 == 0)
                {
                    resendPlaylistButtons();
                }
                
                // Send song browser after playing a song
                sendSongBrowser();
            }
        }
        
        @Override
        public void onModalInteraction(ModalInteractionEvent event)
        {
            if(!event.getModalId().equals("youtube_modal"))
                return;
                
            String youtubeUrl = event.getValue("youtube_url").getAsString();
            
            if(youtubeUrl == null || youtubeUrl.trim().isEmpty())
            {
                event.reply("❌ | Please provide a valid YouTube URL or search query!").setEphemeral(true).queue();
                return;
            }
            
            // Check if user is in voice channel
            if(originalEvent.getMember().getVoiceState() == null || originalEvent.getMember().getVoiceState().getChannel() == null)
            {
                event.reply("❌ | You need to be in a voice channel!").setEphemeral(true).queue();
                return;
            }
            
            AudioHandler handler = (AudioHandler)originalEvent.getGuild().getAudioManager().getSendingHandler();
            if(handler == null)
            {
                event.reply("❌ | Audio handler not available!").setEphemeral(true).queue();
                return;
            }
            
            // If not a URL, prepend ytsearch:
            final String searchQuery;
            if(!youtubeUrl.startsWith("http://") && !youtubeUrl.startsWith("https://"))
            {
                searchQuery = "ytsearch:" + youtubeUrl;
            }
            else
            {
                searchQuery = youtubeUrl;
            }
            
            event.deferReply(true).queue(hook -> {
                bot.getPlayerManager().loadItemOrdered(originalEvent.getGuild(), searchQuery, new AudioLoadResultHandler()
                {
                    @Override
                    public void trackLoaded(AudioTrack track)
                    {
                        if(bot.getConfig().isTooLong(track))
                        {
                            hook.editOriginal("❌ | This track is longer than the allowed maximum!").queue();
                            return;
                        }
                        
                        // Play instantly - add to front and skip current
                        handler.addTrackToFront(new QueuedTrack(track, new RequestMetadata(event.getUser(), new RequestMetadata.RequestInfo("YouTube", track.getInfo().uri))));
                        if(handler.getPlayer().getPlayingTrack() != null)
                        {
                            handler.getPlayer().stopTrack();
                        }
                        
                        hook.editOriginal("▶️ | Now playing: **" + track.getInfo().title + "**").queue();
                    }
                    
                    @Override
                    public void playlistLoaded(AudioPlaylist playlist)
                    {
                        if(playlist.isSearchResult())
                        {
                            // Take first search result
                            AudioTrack track = playlist.getTracks().get(0);
                            
                            if(bot.getConfig().isTooLong(track))
                            {
                                hook.editOriginal("❌ | This track is longer than the allowed maximum!").queue();
                                return;
                            }
                            
                            // Play instantly
                            handler.addTrackToFront(new QueuedTrack(track, new RequestMetadata(event.getUser(), new RequestMetadata.RequestInfo("YouTube Search", track.getInfo().uri))));
                            if(handler.getPlayer().getPlayingTrack() != null)
                            {
                                handler.getPlayer().stopTrack();
                            }
                            
                            hook.editOriginal("▶️ | Now playing: **" + track.getInfo().title + "** (from search)").queue();
                        }
                        else
                        {
                            // It's an actual playlist - play first track instantly, queue the rest
                            if(playlist.getTracks().isEmpty())
                            {
                                hook.editOriginal("❌ | Playlist is empty!").queue();
                                return;
                            }
                            
                            // Clear queue and add all tracks
                            handler.getQueue().clear();
                            
                            int count = 0;
                            for(AudioTrack track : playlist.getTracks())
                            {
                                if(!bot.getConfig().isTooLong(track))
                                {
                                    handler.addTrack(new QueuedTrack(track, new RequestMetadata(event.getUser(), new RequestMetadata.RequestInfo(playlist.getName(), track.getInfo().uri))));
                                    count++;
                                }
                            }
                            
                            if(count == 0)
                            {
                                hook.editOriginal("❌ | All tracks in the playlist are too long!").queue();
                            }
                            else
                            {
                                // Stop current track to start playing the playlist
                                if(handler.getPlayer().getPlayingTrack() != null)
                                {
                                    handler.getPlayer().stopTrack();
                                }
                                
                                hook.editOriginal("▶️ | Now playing playlist: **" + playlist.getName() + "** (" + count + " tracks)").queue();
                            }
                        }
                    }
                    
                    @Override
                    public void noMatches()
                    {
                        hook.editOriginal("❌ | No results found for: " + youtubeUrl).queue();
                    }
                    
                    @Override
                    public void loadFailed(FriendlyException exception)
                    {
                        hook.editOriginal("❌ | Failed to load: " + exception.getMessage()).queue();
                    }
                });
            });
        }
    }
}
