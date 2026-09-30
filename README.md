# Initial Project Proposal

Our project will be a digital project manager that aims to allow teams to share files, organize tasks, and plan work phases.  
The UI will be built to resemble a ‘Kanban’ style project board.  The main ‘Home’ UI window will feature three vertical sub windows.  
These windows will be labeled:  ‘To Do’, ‘In Progress’, and ‘Review’.  
Each of these sub windows will allow team mates to do a unique set of things to progress in a project.

### To Do

The To Do UI will feature all of the tasks that are not currently being worked on.  From this screen a user will be able to select any task that the team has imputed for the project to move over to the ‘in progress’ window.  A task will stay in the in progress window unless a user decided to return it to the To Do window for another team member to work on.  If this is the case, the implemented file system will allow a user to view a previously worked on task’s associated files, and create their own copy to edit.

### In Progress:

The In Review UI board will show all of the tasks that are currently being worked on, as well as who is working on it.  The file system will have a read only property on tasks currently being worked on, so that other members can view progress, but not interfere with the current works. 

### Review

A task will be submitted to the Review board for other users to review and make notes on.  Here a team can make a decision whether or not a task in Review is ready to be marked as complete, or sent back to the To Do board for further refinement.   


### File System

The file system will be a simple layer of directories that will hold files being worked on. A sample of the structure will be as follows: 

{Project_name.head_directory}  -->
          {User_1.directory}, {User_2.directory}  # permission based directories -->
          {ToDo.task(example)}       {{ToDo.task(example)}   --->
	File.file			      


### Future work if time permits

##### The following is a list of things that we would like to implement into the project if time permits:

##### User Canvas board
- Each user will have their own canvas window to visual files and make notes

##### LLM Project organizer
- An open source AI API call would be used to recursively break down a project into To Do tasks
- A small parameter LLM will be called that will given a hard coded prompt and notes provided by the team on what their project is
- The prompt will have spaces that a team will fill in using details of their project 
- Ex. ‘We are a ___ that is developing ___.  Our goals are ___; ect
- The goal of the LLM would be to help the team brainstorm and prioritize tasks

##### Obsidian API
- We could call the Obsidian API to map out and graph tasks as nodes that connect to tasks that depend on each other


### Architecture
##### The following are some of the tools we will use to build the project
- Java
- HTML
- CSS
- JavaScript
- SQL
